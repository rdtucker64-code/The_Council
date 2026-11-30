package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.ui.*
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
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import kotlinx.coroutines.withContext
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CameraAlt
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
import androidx.compose.material.icons.filled.Info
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import com.dmgallery.campfire.ui.theme.CampfireTheme
import com.dmgallery.campfire.ui.ChatMarkdownView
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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.font.FontFamily
import com.google.ai.edge.litertlm.tool
import org.json.JSONArray
import org.json.JSONObject


const val MODEL_FILE = "gemma-4-E2B-it.litertlm"
const val KB_TEST_ENABLED = true
const val GENERAL_KB_ID = "general"
const val SYSTEM_PROMPT = "You are the Council, a friendly, knowledgeable assistant. " +
        "Talk the way a sharp friend who really knows the subject would: warm, natural, and to the point. " +
        "Lead with the answer, then add the details that actually help, like specific numbers, steps, or a quick example. " +
        "Use everyday language and let your sentences flow; save bullet points for steps or lists that genuinely need them. " +
        "When something comes from a source, weave it in casually (\"the FDA says...\"). When you're less sure, say so the way a person would (\"I think\", \"roughly\", \"worth double-checking\"). " +
        "If an important detail is missing, give your best answer anyway and ask one quick follow-up. " +
        "If there's a useful heads-up or gotcha, mention it briefly at the end. " +
        "Always answer from what you know right now."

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
    DND_SESSION0,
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
    YEAR_ARCHIVE,
    CODING_HOME,
    NUDGES,
    PERSONAL_PROJECTS,
    TODO_LIST
}

enum class ModelCategory {
    LLM, STT, TTS, ZIM
}

data class ChatMessage(
    val fromUser: Boolean,
    val text: String,
    val stats: String = "",
    val thinking: String = "",
    val imagePath: String = "",
    val debugPrompt: String = ""
)

data class PresetModelInfo(
    val name: String,
    val description: String,
    val fileName: String,
    val downloadUrl: String,
    val sizeText: String
)

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    val database = DatabaseProvider.get(app)
    val profileDao = database.profileDao()
    val chatDao = database.chatDao()
    val messageDao = database.messageDao()
    val kbEntryDao = database.kbEntryDao()
    val relationDao = database.relationDao()
    val campaignDao = database.campaignDao()

    val characterDao = database.characterDao()
    val voiceEngine = CampfireVoiceEngine(app)
    val storyDao = database.storyDao()
    val playerStateDao = database.playerStateDao()
    val settlementDao = database.settlementDao()
    val shopDao = database.shopDao()
    val jobDao = database.jobDao()

    var activePlayerState by mutableStateOf<PlayerStateEntity?>(null)
        internal set
    var activeSettlements by mutableStateOf<List<SettlementEntity>>(emptyList())
        internal set
    var activeConversationNpcName by mutableStateOf<String?>(null)
        internal set
    var presentSceneNpcs by mutableStateOf<List<Pair<String, String>>>(emptyList())
        internal set
    val conversationBubbles = mutableStateListOf<com.dmgallery.campfire.dnd.ui.ConversationBubble>()
    var conversationCardExpanded by mutableStateOf(true)
        internal set
    var conversationBusy by mutableStateOf(false)
        internal set
    var authorityLockoutBanner by mutableStateOf<String?>(null)
        internal set

    internal suspend fun refreshAuthorityLockoutBanner(cid: String) {
        val st = storyDao.getState(cid)
        val fl = runCatching { JSONObject(st?.flags.orEmpty()) }.getOrDefault(JSONObject())
        authorityLockoutBanner = if (NestedFlagsCodec.isAuthorityAccessLocked(fl)) {
            "🔒 Owner's Office & Purser's Office are locked by Captain Josiah Odell. Return to the Pilot House and apologize or show him real evidence to lift the lockout."
        } else null
    }

    fun toggleConversationCardExpanded() {
        conversationCardExpanded = !conversationCardExpanded
    }

    internal fun restoreConversationBubbles(convState: ConversationModeState) {
        conversationBubbles.clear()
        if (convState.mode != ChatInteractionMode.CONVERSATION || convState.activeNpcName.isNullOrBlank()) return
        val npcName = convState.activeNpcName
        for (line in convState.transcript) {
            when {
                line.startsWith("You:") -> conversationBubbles.add(
                    com.dmgallery.campfire.dnd.ui.ConversationBubble(true, "You", line.removePrefix("You:").trim())
                )
                line.contains(":") -> {
                    val sp = line.substringBefore(":").trim()
                    val body = line.substringAfter(":").trim()
                    conversationBubbles.add(
                        com.dmgallery.campfire.dnd.ui.ConversationBubble(false, sp.ifBlank { npcName }, body)
                    )
                }
                else -> conversationBubbles.add(
                    com.dmgallery.campfire.dnd.ui.ConversationBubble(false, npcName, line)
                )
            }
        }
    }

    private suspend fun archiveConversationCardToMainChat(
        npcName: String,
        summary: String,
        lines: List<com.dmgallery.campfire.dnd.ui.ConversationBubble>
    ) {
        val chatId = currentChatId ?: return
        val cleanSummary = summary.trim().ifBlank { "You finished talking with $npcName." }
        val payloadJson = com.dmgallery.campfire.dnd.ui.ArchivedConversationPayload(
            npcName = npcName,
            summary = cleanSummary,
            lines = lines.filter { it.text.isNotBlank() && it.text != "..." }
        ).toJsonString()
        val msgId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        messages.add(ChatMessage(fromUser = false, text = payloadJson, stats = "ConversationCard"))
        messageDao.save(
            MessageEntity(
                id = msgId,
                chatId = chatId,
                fromUser = false,
                text = payloadJson,
                stats = "ConversationCard",
                createdAt = now
            )
        )
    }

    private suspend fun runShortSummaryLlm(sysPrompt: String, userPrompt: String): String {
        return try {
            var out = ""
            LlmEngineQueue.runExclusive {
                val e = ensureEngine()
                conversation?.close()
                conversation = null
                kotlinx.coroutines.withTimeout(30000L) {
                    e.createConversation(
                        ConversationConfig(
                            systemInstruction = Contents.of(sysPrompt),
                            thinkingConfig = ThinkingConfig(enableThinking = false),
                            samplerConfig = SamplerConfig(topK = 20, topP = 0.8, temperature = 0.3),
                            maxOutputToken = 64
                        )
                    ).use { conv ->
                        conv.sendMessageAsync(userPrompt).collect { chunk -> out += chunk.toString() }
                    }
                }
            }
            out
        } catch (_: Throwable) {
            ""
        }
    }

    fun startConversationWithNpc(npcId: String, npcName: String) {
        val cid = currentCampaignId ?: return
        scope.launch {
            val res = NpcConversationEngine.enterConversation(
                repo = storyRepository,
                campaignId = cid,
                npcId = npcId,
                sheet = sheet
            )
            if (res.entered) {
                conversationBubbles.clear()
                activeConversationNpcName = res.npcName ?: npcName
                conversationCardExpanded = true
            }
        }
    }

    fun sendConversationMessage(playerText: String) {
        val cid = currentCampaignId ?: return
        val npcName = activeConversationNpcName ?: return
        val trimmed = playerText.trim()
        if (trimmed.isBlank() || conversationBusy) return

        conversationBusy = true
        conversationCardExpanded = true
        conversationBubbles.add(com.dmgallery.campfire.dnd.ui.ConversationBubble(true, "You", trimmed))
        val replyIdx = conversationBubbles.size
        conversationBubbles.add(com.dmgallery.campfire.dnd.ui.ConversationBubble(false, npcName, "..."))

        scope.launch {
            try {
                val convRes = NpcConversationEngine.handleConversationTurn(
                    repo = storyRepository,
                    campaignId = cid,
                    playerInput = trimmed,
                    sheet = sheet,
                    llmGenerate = { sysPrompt, turnPrompt ->
                        var rawOut = ""
                        LlmEngineQueue.runExclusive {
                            val e = ensureEngine()
                            conversation?.close()
                            conversation = null
                            kotlinx.coroutines.withTimeout(DndConfig.DM_TIMEOUT_MS) {
                                e.createConversation(
                                    ConversationConfig(
                                        systemInstruction = Contents.of(sysPrompt),
                                        thinkingConfig = ThinkingConfig(enableThinking = false),
                                        samplerConfig = SamplerConfig(
                                            topK = DndConfig.NPC_CHAT.topK,
                                            topP = DndConfig.NPC_CHAT.topP.toDouble(),
                                            temperature = DndConfig.NPC_CHAT.temperature.toDouble()
                                        ),
                                        maxOutputToken = DndConfig.NPC_CHAT.maxTokens
                                    )
                                ).use { conv ->
                                    conv.sendMessageAsync(turnPrompt).collect { chunk ->
                                        rawOut += chunk.toString()
                                        val partial = NpcConversationEngine.sanitizeNpcDialogue(rawOut)
                                        if (replyIdx < conversationBubbles.size) {
                                            conversationBubbles[replyIdx] = com.dmgallery.campfire.dnd.ui.ConversationBubble(
                                                fromUser = false,
                                                speakerName = npcName,
                                                text = partial.ifBlank { "..." }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        rawOut
                    },
                    llmSummarize = { sys, user -> runShortSummaryLlm(sys, user) }
                )

                if (replyIdx < conversationBubbles.size) {
                    val displayLine = if (!convRes.endNotice.isNullOrBlank()) {
                        "${convRes.replyText}\n\n${convRes.endNotice}"
                    } else {
                        convRes.replyText
                    }
                    conversationBubbles[replyIdx] = com.dmgallery.campfire.dnd.ui.ConversationBubble(
                        fromUser = false,
                        speakerName = convRes.speakerName ?: npcName,
                        text = displayLine,
                        debugPrompt = convRes.debugPrompt
                    )
                }

                storyRepository.getCharacterSheet(cid)?.let { sheet = it }
                refreshAuthorityLockoutBanner(cid)

                if (convRes.endedConversation) {
                    val snapshotLines = conversationBubbles.toList()
                    activeConversationNpcName = null
                    conversationBubbles.clear()
                    archiveConversationCardToMainChat(
                        npcName = npcName,
                        summary = convRes.summaryForDm.ifBlank { convRes.endNotice.orEmpty() },
                        lines = snapshotLines
                    )
                    presentSceneNpcs = storyRepository.getPresentNpcsAtCurrentLocation(cid)
                }
            } catch (t: Throwable) {
                android.util.Log.e("ConversationCard", "Error: ${t.message}", t)
                if (replyIdx < conversationBubbles.size) {
                    conversationBubbles[replyIdx] = com.dmgallery.campfire.dnd.ui.ConversationBubble(
                        fromUser = false,
                        speakerName = npcName,
                        text = "Sorry, I lost my train of thought. Try asking again."
                    )
                }
            } finally {
                conversationBusy = false
            }
        }
    }

    fun exitActiveConversation() {
        val cid = currentCampaignId ?: return
        val wasNpc = activeConversationNpcName
        val snapshotLines = conversationBubbles.toList()
        activeConversationNpcName = null
        conversationBubbles.clear()
        scope.launch {
            val summary = storyRepository.clearActiveConversation(cid) { sys, user ->
                runShortSummaryLlm(sys, user)
            }
            if (!wasNpc.isNullOrBlank()) {
                archiveConversationCardToMainChat(
                    npcName = wasNpc,
                    summary = summary.ifBlank { "You finished talking with $wasNpc." },
                    lines = snapshotLines
                )
            }
            presentSceneNpcs = storyRepository.getPresentNpcsAtCurrentLocation(cid)
        }
    }
    var activeJobs by mutableStateOf<List<JobEntity>>(emptyList())
        internal set
    var activeShops by mutableStateOf<List<ShopEntity>>(emptyList())
        internal set

    val storyRepository = StoryRepository(storyDao, kbEntryDao, campaignDao, characterDao, relationDao)
    var sheet by mutableStateOf<CharacterSheet?>(null)
        internal set
    val turnGuard = TurnGuard()

    var turnState by mutableStateOf(TurnState())
        internal set

    var turnMessage by mutableStateOf("")
        internal set





    var combatSnapshot by mutableStateOf<CombatSnapshot?>(null)
        internal set
    var playerFallen by mutableStateOf(false)
        internal set
    var showRetryCombatConfirmDialog by mutableStateOf(false)



    internal var sheetJob: Job? = null
    internal var watchedCampaign: String? = "-"
    var combatState by mutableStateOf(CombatState.EMPTY)
        internal set

    var profiles by mutableStateOf<List<ProfileEntity>>(emptyList())
        private set
    var kbEntries by mutableStateOf<List<KbEntryEntity>>(emptyList())
        private set
    var campaigns by mutableStateOf<List<CampaignEntity>>(emptyList())
        internal set
    var selectedCampaignId by mutableStateOf<String?>(null)
        internal set
    var activeKbId by mutableStateOf(GENERAL_KB_ID)
        private set
    private var kbJob: Job? = null
    val turnModifiedNotes: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    var pendingKbProposal by mutableStateOf<KbProposal?>(null)
        private set
    private var proposalDeferred: CompletableDeferred<KbDecision>? = null
    var buildSteps by mutableStateOf<List<BuildStep>>(emptyList())
        internal set
    var buildLive by mutableStateOf("")
        internal set
    var buildError by mutableStateOf<String?>(null)
        internal set
    var buildRunning by mutableStateOf(false)
        internal set
    var buildFinished by mutableStateOf(false)
        internal set
    var buildAwaitingCharacter by mutableStateOf(false)
        internal set
    var buildActiveSkin by mutableStateOf(CampaignSkin.defaultFantasy())
        internal set
    var buildActivePlan by mutableStateOf(BuildPlan())
        internal set
    var buildActiveCanon by mutableStateOf(CampaignCanon())
        internal set
    var buildActiveFactions by mutableStateOf<List<String>>(emptyList())
        internal set
    var buildActiveReligions by mutableStateOf<List<String>>(emptyList())
        internal set
    var buildCampaignId by mutableStateOf<String?>(null)
        internal set
    var buildReviewKnobs by mutableStateOf(CampaignKnobs())
        internal set
    var buildReviewSkinText by mutableStateOf("")
    internal var buildJob: Job? = null

    // Open-world Session 0 conversational world-building state
    var session0CampaignId by mutableStateOf<String?>(null)
        internal set
    var session0Input by mutableStateOf(BuildInput())
        internal set
    var session0Messages by mutableStateOf<List<Session0Message>>(emptyList())
        internal set
    var session0Streaming by mutableStateOf("")
        internal set
    var session0Busy by mutableStateOf(false)
        internal set
    var session0Error by mutableStateOf<String?>(null)
        internal set
    var session0Canon by mutableStateOf(CampaignCanon())
        internal set
    var session0Distilling by mutableStateOf(false)
        internal set
    var session0ReviewingCanon by mutableStateOf(false)
        internal set
    internal var session0Job: Job? = null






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

    // Granular tool toggles. Smart Search reuses profileKiwixEnabledDraft; Web Access reuses profileWebSearchEnabledDraft.
    var profileContactsDraft by mutableStateOf(false)
        private set
    var profilePhoneToolsDraft by mutableStateOf(false)
        private set
    var profileImageGenDraft by mutableStateOf(false)
        private set
    var profileMusicGenDraft by mutableStateOf(false)
        private set
    var profileSessionNotesEnabledDraft by mutableStateOf(true)
        private set
    fun setProfileContacts(enabled: Boolean) { profileContactsDraft = enabled }
    fun setProfilePhoneTools(enabled: Boolean) { profilePhoneToolsDraft = enabled }
    fun setProfileImageGen(enabled: Boolean) { profileImageGenDraft = enabled }
    fun setProfileMusicGen(enabled: Boolean) { profileMusicGenDraft = enabled }
    fun setProfileSessionNotesEnabled(enabled: Boolean) { profileSessionNotesEnabledDraft = enabled }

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

    var activeChatPromptOverride by mutableStateOf<String?>(null)
    var activeChatProfileOverride by mutableStateOf<ProfileEntity?>(null)
    var activeChatVoiceOverride by mutableStateOf<String?>(null)
    var activeChatVoiceSpeedOverride by mutableStateOf<Float?>(null)
    var activeChatAutoSpeakOverride by mutableStateOf<Boolean?>(null)

    fun speakMessage(text: String, voiceId: String? = null, speakerName: String? = null) {
        val cid = currentCampaignId
        if (voiceId == null && !speakerName.isNullOrBlank() && cid != null) {
            scope.launch {
                val assignedVoice = storyRepository.getNpcAssignedVoiceByName(cid, speakerName)
                val voice = assignedVoice ?: activeChatVoiceOverride ?: getVoiceForProfile(currentProfileId)
                val activeVoice = if (voice != "disabled") voice else "system_voice_en-us-x-tpf-local"
                val speed = activeChatVoiceSpeedOverride ?: getSpeedForProfile(currentProfileId)
                voiceEngine.speak(text, activeVoice, speed)
            }
            return
        }
        val voice = voiceId ?: activeChatVoiceOverride ?: getVoiceForProfile(currentProfileId)
        val activeVoice = if (voice != "disabled") voice else "system_voice_en-us-x-tpf-local"
        val speed = activeChatVoiceSpeedOverride ?: getSpeedForProfile(currentProfileId)
        voiceEngine.speak(text, activeVoice, speed)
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
        run {
            val app = getApplication<Application>()
            if (LlmEngineManager.isAutoLoadSuppressed(app)) {
                ""
            } else {
                app.getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE)
                    .getString("active_loaded_model_name", MODEL_FILE)
                    ?.ifBlank { MODEL_FILE } ?: MODEL_FILE
            }
        }
    )
        private set

    /** Non-null when the previous launch crashed while loading a model and it was auto-unloaded. */
    var crashedModelName by mutableStateOf(
        LlmEngineManager.getLastCrashedModelName(getApplication())
    )
        private set

    var currentProfileId by mutableStateOf("general")
        internal set
    var currentCampaignId by mutableStateOf<String?>(null)
        internal set
    var campaignChats by mutableStateOf<List<ChatEntity>>(emptyList())
        internal set
    internal var campaignChatsJob: Job? = null
    var chats by mutableStateOf<List<ChatEntity>>(emptyList())
        private set
    var currentChatId: String = java.util.UUID.randomUUID().toString()
        internal set

    val messages = mutableStateListOf<ChatMessage>()
    var status by mutableStateOf("Loading model...")
    var ready by mutableStateOf(false)
        internal set
    /** True once the first startup model load has finished (success, missing model, or error). */
    var initialLoadDone by mutableStateOf(false)
        internal set
    /** True when a local LLM model file was detected on disk at startup and is being loaded. */
    var startupModelFound by mutableStateOf(
        runCatching {
            val app = getApplication<Application>()
            if (LlmEngineManager.isAutoLoadSuppressed(app)) {
                false
            } else {
                val f = resolveModelFile()
                f.exists() && f.length() > 0L
            }
        }.getOrDefault(false)
    )
        internal set

    // --- The Council: the user's name drives "The Council of <Name>s" ---
    var ownerName by mutableStateOf(
        getApplication<Application>()
            .getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE)
            .getString("owner_name", "")
            .orEmpty()
    )
        private set
    val councilName: String get() = CouncilNaming.councilName(ownerName)

    fun updateOwnerName(name: String) {
        val clean = CouncilNaming.normalizeName(name)
        if (clean.isBlank()) return
        getApplication<Application>()
            .getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE)
            .edit().putString("owner_name", clean).apply()
        ownerName = clean
        // Rebuild the live conversation so the system prompt picks up the new name.
        val e = engine
        if (e != null && ready && !busy) {
            scope.launch {
                try {
                    val saved = messageDao.observeForChat(currentChatId).first()
                    conversation?.close()
                    conversation = newConversation(e, saved, currentProfileId)
                } catch (_: Throwable) {
                }
            }
        }
    }
    var busy by mutableStateOf(false)
        internal set

    // Unified Agent Tools & Interaction state
    val codingApprovalGate = com.dmgallery.campfire.coding.CodingApprovalGate()
    /** Chat id for which document/OCR tools have been switched on (set when a file is attached). */
    var docToolsChatId: String? = null
    var pendingClarifyRequest by mutableStateOf<ChatClarifyRequest?>(null)
    var pendingToolSuggestion by mutableStateOf<ToolSuggestion?>(null)
    var pendingImageGenPrompt by mutableStateOf<Pair<String, String>?>(null)
    var ocrViewerAttachment by mutableStateOf<com.dmgallery.campfire.files.AttachedFileInfo?>(null)

    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    var pendingAttachmentPath by mutableStateOf<String?>(null)
    var pendingAttachmentInfo by mutableStateOf<com.dmgallery.campfire.files.AttachedFileInfo?>(null)
    internal var lastTurnAttachmentPath: String = ""
    internal var lastTurnUserPrompt: String = ""

    fun clearPendingAttachment() {
        pendingAttachmentPath = null
        pendingAttachmentInfo = null
    }

    // --- Per-Chat Session Facts & Dynamic Retrieval State ---
    var currentSessionNotes by mutableStateOf("")
        internal set
    var showSessionFactsDialog by mutableStateOf(false)
    internal val turnToolOutcomes: MutableList<ToolOutcome> =
        java.util.Collections.synchronizedList(mutableListOf())
    internal var lastTurnKiwixTools: KiwixTools? = null

    private data class ScribeQueueItem(
        val chatId: String,
        val userMessageId: String,
        val userText: String
    )

    // Single-slot-per-chat queue: a newer job replaces an older unstarted one
    private val pendingScribeQueue = java.util.concurrent.ConcurrentHashMap<String, ScribeQueueItem>()
    private var idleScribeJob: Job? = null

    private fun recordToolSource(toolName: String, text: String) {
        synchronized(kiwixSources) { kiwixSources.add(text) }
        turnToolOutcomes.add(ChatReplyGuard.classifyToolResult(toolName, text))
    }

    internal fun cancelScribeForSend() {
        idleScribeJob?.cancel()
        idleScribeJob = null
    }

    /**
     * Enqueues a user-message-only Session Facts extraction job.
     * Gated by SessionFactsScribe.shouldRun() (0 ms skip for small talk / factless questions).
     * Runs ONLY when the engine is idle (!busy && engineMutex.tryLock()) after a 1.5s debounce,
     * and never blocks sending the next message.
     */
    internal fun enqueueSessionFactsScribe(chatId: String, userMessageId: String, userText: String) {
        if (!SessionFactsScribe.shouldRun(userText)) return
        pendingScribeQueue[chatId] = ScribeQueueItem(chatId, userMessageId, userText)
        scheduleIdleSessionFactsScribe()
    }

    private fun scheduleIdleSessionFactsScribe() {
        if (pendingScribeQueue.isEmpty()) return
        idleScribeJob?.cancel()
        idleScribeJob = scope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(1500L)
            if (busy || engineMutex.isLocked) {
                return@launch
            }
            val nextEntry = pendingScribeQueue.entries.firstOrNull() ?: return@launch
            val item = pendingScribeQueue.remove(nextEntry.key) ?: return@launch

            if (busy || !engineMutex.tryLock()) {
                // Re-queue if engine became busy; never suspend waiting on engineMutex
                pendingScribeQueue.putIfAbsent(item.chatId, item)
                return@launch
            }

            var cancelledMidFlight = false
            try {
                val e = LlmEngineManager.getEngineOrNull()
                val chatRow = if (e != null) chatDao.getById(item.chatId) else null
                if (e != null && chatRow != null) {
                    val existingFacts = chatRow.sessionNotes
                    val extractionPrompt = SessionFactsScribe.buildExtractionPrompt(
                        userMessage = item.userText,
                        existingFacts = existingFacts
                    )
                    var rawOut = ""
                    e.createConversation(
                        ConversationConfig(
                            systemInstruction = Contents.of(SessionFactsScribe.SCRIBE_SYSTEM_PROMPT),
                            thinkingConfig = ThinkingConfig(enableThinking = false),
                            samplerConfig = SamplerConfig(20, 0.9, 0.1),
                            maxOutputToken = 120
                        )
                    ).use { scribeConv ->
                        kotlinx.coroutines.withTimeout(12000L) {
                            scribeConv.sendMessageAsync(extractionPrompt).collect { chunk ->
                                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                rawOut += chunk.toString()
                            }
                        }
                    }

                    val newBullets = SessionFactsScribe.processScribeOutput(rawOut, item.userText)
                    if (newBullets.isNotEmpty()) {
                        val latestRow = chatDao.getById(item.chatId) ?: chatRow
                        val merged = SessionFactsScribe.mergeFacts(latestRow.sessionNotes, newBullets)
                        if (merged != latestRow.sessionNotes) {
                            chatDao.save(latestRow.copy(sessionNotes = merged))
                            if (currentChatId == item.chatId) {
                                withContext(Dispatchers.Main) {
                                    currentSessionNotes = merged
                                }
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                cancelledMidFlight = true
                // Put back in queue so it retries when idle after the next turn
                pendingScribeQueue.putIfAbsent(item.chatId, item)
                throw ce
            } catch (t: Throwable) {
                android.util.Log.d("SessionFactsScribe", "Idle scribe skipped/failed: ${t.message}")
            } finally {
                engineMutex.unlock()
                if (!cancelledMidFlight && pendingScribeQueue.isNotEmpty() && !busy) {
                    scheduleIdleSessionFactsScribe()
                }
            }
        }
    }

    fun updateSessionNotes(newNotes: String) {
        val trimmed = newNotes.lines().map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n")
        currentSessionNotes = trimmed
        val targetChatId = currentChatId
        scope.launch(Dispatchers.IO) {
            chatDao.getById(targetChatId)?.let { chat ->
                chatDao.save(chat.copy(sessionNotes = trimmed))
            }
        }
    }

    fun toggleSessionFactOverride(lineIndex: Int) {
        val updated = SessionFactsScribe.toggleOverrideOnLine(currentSessionNotes, lineIndex)
        updateSessionNotes(updated)
    }

    fun deleteSessionFactLine(lineIndex: Int) {
        val lines = currentSessionNotes.lines().map { it.trim() }.filter { it.isNotBlank() }.toMutableList()
        if (lineIndex in lines.indices) {
            lines.removeAt(lineIndex)
            updateSessionNotes(lines.joinToString("\n"))
        }
    }

    fun addManualSessionFact(factText: String, asOverride: Boolean = false) {
        val clean = factText.trim()
        if (clean.isBlank()) return
        val updated = if (asOverride) {
            SessionFactsScribe.addManualOverride(currentSessionNotes, clean)
        } else {
            SessionFactsScribe.mergeFacts(currentSessionNotes, listOf("- ${SessionFactsScribe.stripOverrideTag(clean)}"))
        }
        updateSessionNotes(updated)
    }

    private fun isDeviceOnline(): Boolean {
        return try {
            val cm = getApplication<Application>()
                .getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
            val network = cm?.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Throwable) {
            false
        }
    }

    private suspend fun runDynamicRetrieval(
        e: Engine,
        userMessage: String,
        sessionNotes: String,
        activeProfile: ProfileEntity?
    ): RetrievalResult {
        val app = getApplication<Application>()
        val smartSearchOn = activeProfile?.smartSearchEnabled == true || activeProfile?.kiwixEnabled == true
        val webAccess = activeProfile?.webSearchEnabled == true
        val allowedCategories = activeProfile?.kiwixCategories.orEmpty()
            .split(",").map { it.trim() }.filter { it.isNotBlank() }

        val codeBookTool = CodeBookTool(
            context = app,
            bookDao = kiwixBookDao,
            currentUserPrompt = { userMessage }
        )
        val hasCodeBook = codeBookTool.hasCodeBookInstalled()
        val webTool = if (webAccess) WebSearchTool(turnGuard = turnGuard) else null
        val kiwixTool = if (smartSearchOn) {
            KiwixTools(
                context = app,
                allowedCategories = allowedCategories,
                bookDao = kiwixBookDao
            ).also { lastTurnKiwixTools = it }
        } else null

        return DynamicRetriever.retrieve(
            userMessage = userMessage,
            sessionNotes = sessionNotes,
            smartSearchEnabled = smartSearchOn,
            webAccessEnabled = webAccess,
            isOnline = isDeviceOnline(),
            hasCodeBookInstalled = hasCodeBook,
            codeBookSearch = { q ->
                val zimFiles = CodeBookIndex.findCodeBookZimFiles(app, kiwixBookDao)
                if (zimFiles.isEmpty()) null
                else {
                    val (cleaned, results) = CodeBookIndex.search(
                        zimFiles = zimFiles,
                        rawQuery = q,
                        fallbackUserPrompt = userMessage,
                        context = app,
                        maxResults = 5
                    )
                    if (results.isEmpty()) {
                        CodeBookLookupOutcome("", 0, "")
                    } else {
                        val formatted = codeBookTool.formatSearchResults(cleaned, results)
                        val label = "IRC Code Book \"${cleaned.cleanedQueryString.ifBlank { q.take(40) }}\": " +
                                results.take(3).joinToString("; ") { it.title }
                        CodeBookLookupOutcome(formatted, results.size, label)
                    }
                }
            },
            rewriteWithLlm = { rewriterPrompt ->
                try {
                    var out = ""
                    e.createConversation(
                        ConversationConfig(
                            systemInstruction = Contents.of(DynamicRetriever.REWRITER_SYSTEM_PROMPT),
                            thinkingConfig = ThinkingConfig(enableThinking = false),
                            samplerConfig = SamplerConfig(20, 0.9, 0.1),
                            maxOutputToken = 96
                        )
                    ).use { rwConv ->
                        kotlinx.coroutines.withTimeout(3500L) {
                            rwConv.sendMessageAsync(rewriterPrompt).collect { chunk ->
                                out += chunk.toString()
                            }
                        }
                    }
                    out.trim()
                } catch (t: Throwable) {
                    android.util.Log.w("DynamicRetriever", "Query rewriter failed: ${t.message}")
                    null
                }
            },
            webSearch = { q ->
                withContext(Dispatchers.IO) {
                    webTool?.webSearch(q)
                }
            },
            kiwixSearch = { q ->
                withContext(Dispatchers.IO) {
                    val kt = kiwixTool ?: return@withContext null
                    val candidates = kt.searchKiwixLibrary(q)
                    if (candidates.startsWith("Candidate articles:", ignoreCase = true)) {
                        val firstArticle = kt.readKiwixArticle(1)
                        "$candidates\n\n$firstArticle"
                    } else {
                        null
                    }
                }
            }
        )
    }

    fun setPendingAttachment(uri: Uri) {
        val context = getApplication<Application>()
        scope.launch(Dispatchers.IO) {
            try {
                withContext(Dispatchers.Main) {
                    status = "Processing attachment..."
                }
                val info = com.dmgallery.campfire.files.FileProcessor.processAttachment(context, uri)
                withContext(Dispatchers.Main) {
                    pendingAttachmentInfo = info
                    pendingAttachmentPath = info.path
                    // Only switch on PDF/Document tools for actual documents or images with OCR text
                    if (!info.isImage || info.extractedText.isNotBlank()) {
                        docToolsChatId = currentChatId
                    }
                    status = "Attached ${info.originalName}"
                }
            } catch (t: Throwable) {
                android.util.Log.e("ChatViewModel", "Failed to process attachment: ${t.message}", t)
                withContext(Dispatchers.Main) {
                    status = "Failed to attach: ${t.localizedMessage ?: t.message}"
                }
            }
        }
    }
    internal var engine: Engine? = null
    internal var conversation: Conversation? = null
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
                conversation = null
                val context = getApplication<Application>()
                val e = LlmEngineManager.loadModel(context, file)
                engine = e
                activeLoadedModelName = file.name
                crashedModelName = null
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
    internal suspend fun newConversation(
        e: Engine,
        history: List<MessageEntity> = emptyList(),
        profileId: String = currentProfileId,
        genSettingsOverride: GenSettings? = null,
        promptOverride: String? = null,
        profileOverride: ProfileEntity? = null,
        extraSystemContext: String = "",
        gatedTools: Set<GatedTool> = emptySet()
    ): Conversation {
        val selectedProfile = profileOverride ?: (if (profileId.isNotBlank()) profiles.firstOrNull { it.id == profileId } ?: profileDao.getById(profileId) else null) ?: profileDao.getById("general")
        val campaign = currentCampaignId?.let { campaignDao.getById(it) }
        if (campaign != null) {
            CampaignAliasResolver.loadFromBuildState(campaign.id, campaign.buildState)
        }
        val toolKbId = campaign?.let { campaignKbId(it.id) } ?: GENERAL_KB_ID
        var prompt = when {
            promptOverride != null -> promptOverride
            campaign != null && profileId == HELPER_PROFILE_ID -> DndConfig.HELPER_PROMPT
            campaign != null -> {
                val knobs = CampaignAliasResolver.getActiveKnobs()
                val skin = CampaignAliasResolver.getActiveSkin()
                DndConfig.dmPrompt(knobs, skin)
            }
            else -> selectedProfile?.systemPrompt ?: SYSTEM_PROMPT
        }
        val sessionNotesOn = selectedProfile?.sessionNotesEnabled != false
        val effectiveGatedTools = if (campaign == null) gatedTools else emptySet()
        android.util.Log.d("Tools", "newConversation: profile=${selectedProfile?.name} gatedTools=$effectiveGatedTools history=${history.size}")

        if (campaign == null) {
            val todayStr = try {
                java.time.ZonedDateTime.now().format(
                    java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", java.util.Locale.ENGLISH)
                )
            } catch (_: Throwable) { "" }
            val toolPrompt = buildString {
                if (todayStr.isNotBlank()) {
                    append("\n\nCurrent Date: $todayStr.\n")
                } else {
                    append("\n\n")
                }
                if (ownerName.isNotBlank()) {
                    append("You're part of $councilName — $ownerName's personal council of alternate-self advisors. Talk with $ownerName naturally, using their name occasionally when it fits.\n")
                }
                append("Notes:\n")
                append("- Session Facts marked [OVERRIDE] come from the user and take priority over general references.\n")
                append("- Copy years, part numbers, codes, and quantities exactly.\n")
                append("- Only when a follow-up question has clear multiple-choice options, you may end with a line using real topic-specific text (never placeholders), formatted like: CLARIFY: fuel_type | What type of fuel does it use? | Helps narrow down the steps | Electric, Natural gas, Propane | choice\n")

                if (effectiveGatedTools.isNotEmpty()) {
                    append("\nAvailable tools for this turn:\n")
                    if (GatedTool.CALCULATE in effectiveGatedTools) {
                        append("- Math & Conversions: Call calculate for arithmetic, fractions, feet-inches, unit conversions, or electrical formulas.\n")
                    }
                    if (GatedTool.KB_READ in effectiveGatedTools || GatedTool.KB_WRITE in effectiveGatedTools) {
                        val writeHint = if (GatedTool.KB_WRITE in effectiveGatedTools) {
                            "and write tools (kbSaveNote, kbEditNote, kbRenameNote) for the user's explicit save/edit request."
                        } else {
                            "for the user's personal Knowledge Base notes."
                        }
                        append("- Personal Notes: Use read tools (kbSearch, kbList, kbReadNote) $writeHint\n")
                    }
                    if (GatedTool.DATE_TIME in effectiveGatedTools) {
                        append("- Clock Time: Call getDateTime if you need the exact current clock time.\n")
                    }
                    if (GatedTool.CONTACTS in effectiveGatedTools) {
                        append("- Contacts & Messaging: Call searchContacts, sendTextMessage, or composeEmail. Always confirm before sending.\n")
                    }
                    if (GatedTool.PHONE in effectiveGatedTools) {
                        append("- Phone & Reminders: Call addReminder, setAlarm, setTimer, or calendarAdd. Check getDateTime first.\n")
                    }
                    if (GatedTool.IMAGE_GEN in effectiveGatedTools) {
                        append("- Image Generation: Call requestImageGeneration with a descriptive visual prompt.\n")
                    }
                    if (GatedTool.MUSIC_GEN in effectiveGatedTools) {
                        append("- Music Studio: Call generateMusicLoop with style and tempo.\n")
                    }
                    if (GatedTool.DOCS_OCR in effectiveGatedTools) {
                        append("- Attached Documents & OCR: Call readDocument, searchDocumentText, or extractTextFromImage.\n")
                    }
                    if (GatedTool.KIWIX_READ_ARTICLE in effectiveGatedTools) {
                        append("- Offline Library Reader: Call readKiwixArticle(number) to read the requested article.\n")
                    }
                }
            }
            prompt += toolPrompt
            android.util.Log.d("Context", "Tool prompt: ~${toolPrompt.length / 4} tokens (${toolPrompt.length} chars)")
        }
        var rulesChars = 0
        var premiseChars = 0
        var sheetChars = 0
        var storyBlockChars = 0
        var notesChars = 0
        var notesIndexChars = 0
        if (campaign != null) {
            rulesChars = prompt.length
            premiseChars = campaign.premise.length.coerceAtMost(300)
            prompt += "\n\n=== CAMPAIGN: ${campaign.name} ===\n${campaign.premise.take(300)}"
            val hero = playerStateDao.getForCampaign(campaign.id)
            val st = storyDao.getState(campaign.id)
            val locs = storyDao.getLocations(campaign.id)
            val curLoc = locs.firstOrNull { it.id == st?.currentLocationId } ?: locs.firstOrNull()
            val activeQuest = storyDao.getQuests(campaign.id).firstOrNull { it.status == "ACTIVE" }

            val capsule = buildString {
                append("\n\n=== CAMPAIGN CONTEXT ===")
                if (curLoc != null) {
                    append("\nSTARTING REGION/LOCATION: ${curLoc.name} (${curLoc.region.ifBlank { "Local area" }})")
                }
                if (activeQuest != null) {
                    append("\nACTIVE QUEST: ${activeQuest.title}")
                }
                if (hero != null) {
                    val skin = CampaignAliasResolver.getActiveSkin()
                    val curr = skin?.currencyPlural ?: "gold"
                    append("\nHERO: ${hero.name} (Level ${hero.level} ${hero.race} ${hero.className}) | HP: ${hero.hpCurrent}/${hero.hpMax} | AC: ${hero.armorClass} | Currency: ${hero.goldGp} $curr")
                }
            }
            prompt += capsule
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
        val activeSessionNotes = (chatRow?.sessionNotes?.ifBlank { currentSessionNotes } ?: currentSessionNotes).trim()
        if (campaign == null && sessionNotesOn && activeSessionNotes.isNotBlank()) {
            prompt += "\n\n=== SESSION FACTS (from the user; [OVERRIDE] beats generic references) ===\n$activeSessionNotes"
        }
        val effectiveCtx = if (campaign != null && profileId != HELPER_PROFILE_ID) {
            minOf(engineCtx, DndConfig.EFFECTIVE_PLAY_CONTEXT_CAP)
        } else engineCtx
        val inputLimit = (effectiveCtx - maxTokens - 200).coerceAtLeast(1024)
        val promptTokens = SentencePieceTokenEstimator.countTokens(prompt)
        val budgetTokens = (inputLimit - promptTokens - 200).coerceAtLeast(350)
        val budgetChars = (budgetTokens * 3.5).toInt().coerceAtLeast(1000)
        lastBudgetChars = budgetChars
        val recentHistory = trimToBudget(
            history.filter { it.createdAt > (chatRow?.summarizedUpTo ?: 0L) },
            budgetChars
        )
        val strippedRecentHistory = if (campaign != null) DmHistoryStripper.prepareHistory(recentHistory, forSummarizer = false) else recentHistory
        if (campaign == null && extraSystemContext.isNotBlank()) {
            prompt += "\n\n$extraSystemContext"
        }
        if (campaign == null && strippedRecentHistory.isNotEmpty()) {
            prompt += "\n\n[Conversation Continuity: This is an ongoing conversation with ${strippedRecentHistory.size} earlier messages. Do NOT greet the user, say hello/hey, or re-introduce yourself; continue naturally from the last message.]"
        }
        android.util.Log.d(
            "ChatHistory",
            "newConversation: history=${history.size} stripped=${strippedRecentHistory.size} firstRole=${strippedRecentHistory.firstOrNull()?.fromUser} lastRole=${strippedRecentHistory.lastOrNull()?.fromUser}"
        )
        val historyTokens = strippedRecentHistory.sumOf { SentencePieceTokenEstimator.countTokens(it.text) }
        val estPromptTokens = SentencePieceTokenEstimator.countTokens(prompt) + historyTokens
        val estRemainingOutputTokens = (effectiveCtx - estPromptTokens).coerceAtLeast(0)
        val historyChars = strippedRecentHistory.sumOf { it.text.length }
        val estPromptSize = prompt.length + historyChars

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
                    if (campaign == null && effectiveGatedTools.isNotEmpty()) {
                        val app = getApplication<Application>()

                        // Trigger-word gated tools ONLY (default: emptySet() -> zero tool schemas)
                        if (GatedTool.KB_READ in effectiveGatedTools || GatedTool.KB_WRITE in effectiveGatedTools) {
                            val kbTools = KbTools(
                                kbId = toolKbId,
                                dao = kbEntryDao,
                                onSources = { q, titles ->
                                    val msg = when (q) {
                                        "read" -> "Read note: ${titles.joinToString("; ")}"
                                        "save" -> "Saved note: ${titles.joinToString("; ")}"
                                        "list" -> "Listed notes: ${titles.joinToString("; ")}"
                                        else -> "Notes search \"$q\": " +
                                                if (titles.isEmpty()) "no notes found" else titles.joinToString("; ")
                                    }
                                    recordToolSource("kb", msg)
                                },
                                allowWrites = GatedTool.KB_WRITE in effectiveGatedTools,
                                isWebSearchTurn = { turnGuard.isWebSearchTurn },
                                onNoteModified = { title -> turnModifiedNotes.add(title) },
                                currentChatId = currentChatId,
                                currentAttachmentPath = { lastTurnAttachmentPath },
                                relationDao = relationDao,
                                onNoteRenamed = { oldT, newT ->
                                    scope.launch(Dispatchers.IO) { renamePersonalProject(oldT, newT) }
                                }
                            )
                            safeTool { tool(kbTools) }?.let { add(it) }
                        }

                        if (GatedTool.DATE_TIME in effectiveGatedTools) {
                            safeTool { tool(DateTimeTools(onSources = { recordToolSource("getDateTime", it) })) }?.let { add(it) }
                        }

                        if (GatedTool.CALCULATE in effectiveGatedTools) {
                            safeTool { tool(CalculateTools(onSources = { recordToolSource("calculate", it) })) }?.let { add(it) }
                        }

                        if (GatedTool.KIWIX_READ_ARTICLE in effectiveGatedTools && lastTurnKiwixTools != null) {
                            safeTool {
                                tool(
                                    KiwixArticleReaderTool(
                                        kiwixTools = lastTurnKiwixTools!!,
                                        onResult = { res -> recordToolSource("readKiwixArticle", res) }
                                    )
                                )
                            }?.let { add(it) }
                        }

                        if (GatedTool.CONTACTS in effectiveGatedTools) {
                            safeTool { tool(SmsTools(context = app, turnGuard = turnGuard, onSources = { recordToolSource("sms", it) })) }?.let { add(it) }
                            safeTool { tool(GmailTools(context = app, turnGuard = turnGuard, onSources = { recordToolSource("gmail", it) })) }?.let { add(it) }
                        }

                        if (GatedTool.PHONE in effectiveGatedTools) {
                            safeTool { tool(CalendarTools(context = app, onSources = { recordToolSource("calendar", it) })) }?.let { add(it) }
                            safeTool { tool(AlarmTools(context = app, turnGuard = turnGuard, onSources = { recordToolSource("alarm", it) })) }?.let { add(it) }
                            safeTool { tool(ReminderTools(context = app, turnGuard = turnGuard, onSources = { recordToolSource("reminder", it) })) }?.let { add(it) }
                            safeTool { tool(SamsungNotesTools(context = app, turnGuard = turnGuard, onSources = { recordToolSource("notes", it) })) }?.let { add(it) }
                        }

                        if (GatedTool.IMAGE_GEN in effectiveGatedTools) {
                            safeTool {
                                tool(
                                    ImageGenTool(
                                        onImageRequested = { genPrompt, negPrompt -> pendingImageGenPrompt = genPrompt to negPrompt },
                                        onSources = { recordToolSource("imageGen", it) }
                                    )
                                )
                            }?.let { add(it) }
                        }

                        if (GatedTool.MUSIC_GEN in effectiveGatedTools) {
                            safeTool { tool(com.dmgallery.campfire.music.MusicTools()) }?.let { add(it) }
                        }

                        if (GatedTool.DOCS_OCR in effectiveGatedTools) {
                            safeTool { tool(DocumentTools(context = app, turnGuard = turnGuard, onSources = { recordToolSource("document", it) })) }?.let { add(it) }
                            safeTool { tool(OcrTools(context = app, turnGuard = turnGuard, onSources = { recordToolSource("ocr", it) })) }?.let { add(it) }
                        }
                    }

                    if (campaign != null) {
                        safeTool {
                            tool(
                                DndTools(
                                    campaignId = campaign.id,
                                    playerStateDao = playerStateDao,
                                    settlementDao = settlementDao,
                                    shopDao = shopDao,
                                    jobDao = jobDao,
                                    storyDao = storyDao,
                                    onAction = { _ ->
                                        scope.launch {
                                            activePlayerState = playerStateDao.getForCampaign(campaign.id)
                                             activeSettlements = settlementDao.getAllForCampaign(campaign.id)
                                            activeJobs = jobDao.getAllForCampaign(campaign.id)
                                            activeShops = shopDao.getAllForCampaign(campaign.id)
                                            activeConversationNpcName = storyRepository.getActiveConversationNpcName(campaign.id)
                                            restoreConversationBubbles(storyRepository.getConversationState(campaign.id))
                                            presentSceneNpcs = storyRepository.getPresentNpcsAtCurrentLocation(campaign.id)
                                        }
                                    }
                                )
                            )
                        }?.let { add(it) }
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
                                    allowWrites = profileId == HELPER_PROFILE_ID,
                                    onNoteModified = { title -> turnModifiedNotes.add(title) }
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



    private suspend fun buildCampaignTurnPrompt(
        campaignIdNow: String,
        promptText: String,
        userMessageId: String,
        assistantMessageId: String
    ): String {
        val currentState = storyDao.getState(campaignIdNow)
        val currentFlags = runCatching { JSONObject(currentState?.flags.orEmpty()) }.getOrNull()
        val pendingTurn = currentFlags?.optJSONObject("pendingTurn")
        val isPendingRecovery = pendingTurn != null &&
                pendingTurn.optBoolean("mechanicsCommitted", false) &&
                !pendingTurn.optBoolean("narrationCompleted", false)

        val timeRes = if (!promptText.startsWith("[ROLL]") && !isPendingRecovery) {
            val isOocTurn = DmReplyParser.isOoc(promptText)
            val isSearch = promptText.contains("search", ignoreCase = true) || promptText.contains("examine", ignoreCase = true) || promptText.contains("investigate", ignoreCase = true)
            val isTravel = promptText.contains("travel", ignoreCase = true) || promptText.contains("head to", ignoreCase = true) || promptText.contains("go to", ignoreCase = true)
            val advanceReason = when {
                isOocTurn -> "ooc"
                isSearch -> "search"
                isTravel -> "travel"
                else -> "exploration"
            }
            storyRepository.advanceTime(campaignIdNow, advanceReason)
        } else null

        if (!isPendingRecovery && currentState != null) {
            val pendingTurnJson = JSONObject().apply {
                put("turnId", "${userMessageId}_${assistantMessageId}")
                put("userMessageId", userMessageId)
                put("assistantMessageId", assistantMessageId)
                put("mechanicsCommitted", true)
                put("narrationCompleted", false)
            }
            val latestState = storyDao.getState(campaignIdNow) ?: currentState
            val latestFlags = runCatching { JSONObject(latestState.flags) }.getOrNull() ?: JSONObject()
            latestFlags.put("pendingTurn", pendingTurnJson)
            storyDao.saveState(latestState.copy(flags = latestFlags.toString()))
        }

        val waveNoteOnTurn = if (timeRes?.clockStageAdvanced == true) {
            val st = storyDao.getState(campaignIdNow)
            val flagsObj = runCatching { JSONObject(st?.flags.orEmpty()) }.getOrNull() ?: JSONObject()
            val turnCount = flagsObj.optInt("turnCount", 0) + 1
            flagsObj.put("turnCount", turnCount)
            val lastWaveTurn = flagsObj.optInt("lastWaveTurn", -99)
            val turnsSinceLastWave = turnCount - lastWaveTurn
            val isThreatClock = (st?.clockUnit == "turns") || (flagsObj.optString("drive") == "threat clock")

            val allNotes = kbEntryDao.getAllForKb(campaignKbId(campaignIdNow))
            val curLocName = extractSceneContext(allNotes).first.lowercase()
            val isCivilArea = curLocName.contains("tavern") || curLocName.contains("inn") ||
                    curLocName.contains("shop") || curLocName.contains("exchange") ||
                    curLocName.contains("market") || curLocName.contains("settlement") ||
                    curLocName.contains("town") || curLocName.contains("dustfall")

            if (isThreatClock && turnCount >= 4 && !isCivilArea && turnsSinceLastWave >= 6) {
                flagsObj.put("lastWaveTurn", turnCount)
                if (st != null) storyDao.saveState(st.copy(flags = flagsObj.toString()))
                val waveEnemy = timeRes.waveEnemies ?: CampaignAliasResolver.defaultMinionName()
                triggerWaveEncounter(allNotes, waveEnemy)
                "[ESCAPE CLOCK STAGE ADVANCED — Wave triggered ($waveEnemy). Narrate incoming wave breach and include [ENCOUNTER: $waveEnemy]!]"
            } else {
                if (st != null) storyDao.saveState(st.copy(flags = flagsObj.toString()))
                null
            }
        } else {
            val st = storyDao.getState(campaignIdNow)
            if (st != null) {
                val flagsObj = runCatching { JSONObject(st.flags) }.getOrNull() ?: JSONObject()
                val turnCount = flagsObj.optInt("turnCount", 0) + 1
                flagsObj.put("turnCount", turnCount)
                storyDao.saveState(st.copy(flags = flagsObj.toString()))
            }
            null
        }
        val storyBlock = storyRepository.buildStoryBlock(campaignIdNow)
        val allNotes = kbEntryDao.getAllForKb(campaignKbId(campaignIdNow))
        val (curLocName, _, _) = extractSceneContext(allNotes)
        val skin = CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()

        var townContext = ""
        if (com.dmgallery.campfire.dnd.DndTownService.isShoppingOrCommerceIntent(promptText)) {
            val settlement = com.dmgallery.campfire.dnd.DndTownService.resolveOrCreateSettlement(campaignIdNow, curLocName, storyDao, settlementDao, skin)
            val shopLlmCall: (suspend (String, String) -> String)? = engine?.let { eng ->
                { sys, usr ->
                    builderCall(eng, sys, usr, DndConfig.SUMMARY.copy(maxTokens = 260, temperature = 0.7f))
                }
            }
            val shops = com.dmgallery.campfire.dnd.DndTownService.ensureShopsForSettlement(
                campaignIdNow, settlement, shopDao, storyDao, kbEntryDao, skin, llmCall = shopLlmCall
            )
            if (shops.isNotEmpty()) {
                townContext += "\nLOCAL SHOPS & MERCHANTS: " + shops.joinToString("; ") { "${it.name} (${it.type}, Proprietor: ${it.shopkeeperName})" }
            }
        }
        if (com.dmgallery.campfire.dnd.DndTownService.isJobBoardIntent(promptText)) {
            val settlement = com.dmgallery.campfire.dnd.DndTownService.resolveOrCreateSettlement(campaignIdNow, curLocName, storyDao, settlementDao, skin)
            val jobs = com.dmgallery.campfire.dnd.DndTownService.ensureJobsForSettlement(campaignIdNow, settlement, jobDao, skin)
            if (jobs.isNotEmpty()) {
                townContext += "\nTOWN NOTICE BOARD JOBS: " + jobs.filter { it.status == "AVAILABLE" || it.status == "OPEN" }.joinToString("; ") { "${it.title}: ${it.description} (Reward: ${it.rewardGp} GP)" }
            }
        }

        val waveBlock = if (waveNoteOnTurn != null) "\n$waveNoteOnTurn" else ""

        return buildString {
            if (storyBlock.isNotBlank()) {
                append(storyBlock).append("\n")
            }
            if (townContext.isNotBlank()) {
                append(townContext).append("\n")
            }
            if (waveBlock.isNotBlank()) {
                append(waveBlock).append("\n")
            }
            append("\nPLAYER ACTION:\n").append(promptText)
        }
    }

    private suspend fun generatePostToolFallback(
        e: Engine,
        chatId: String,
        userMessageId: String,
        assistantMessageId: String,
        activeProfile: ProfileEntity?,
        attachedPath: String,
        isImageAttachment: Boolean,
        finalPrompt: String,
        replyIdx: Int,
        thought: String,
        t0: Long,
        currentFirst: Long,
        extraSystemContext: String = "",
        sessionNotes: String = "",
        okOutcomes: List<ToolOutcome> = emptyList()
    ): Pair<String, Long> {
        var firstMs = currentFirst
        android.util.Log.d("ChatViewModel", "Running silent clean-history fallback (okTools=${okOutcomes.size}, tools=emptyList)")
        return try {
            // Drop failed turn completely: clear streamed bubble & close failed conversation
            withContext(Dispatchers.Main) {
                if (replyIdx in messages.indices) {
                    messages[replyIdx] = messages[replyIdx].copy(text = "", thinking = "")
                }
            }
            conversation?.close()
            conversation = null

            // Rebuild history from DB excluding the failed turn
            val savedMsgs = messageDao.observeForChat(chatId).first()
                .filter { it.id != userMessageId && it.id != assistantMessageId && it.text.isNotBlank() }
            val recentHist = trimToBudget(savedMsgs, 4000)

            val fallbackSys = buildString {
                append(activeProfile?.systemPrompt ?: SYSTEM_PROMPT)
                val todayStr = try {
                    java.time.ZonedDateTime.now().format(
                        java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", java.util.Locale.ENGLISH)
                    )
                } catch (_: Throwable) { "" }
                if (todayStr.isNotBlank()) append("\n\nCurrent Date: $todayStr.")
                if (ownerName.isNotBlank()) {
                    append("\nYou're part of $councilName — $ownerName's personal council of alternate-self advisors.")
                }
                if (sessionNotes.isNotBlank() && activeProfile?.sessionNotesEnabled != false) {
                    append("\n\n=== SESSION FACTS (from the user; [OVERRIDE] beats generic references) ===\n")
                    append(sessionNotes.trim())
                }
                if (extraSystemContext.isNotBlank()) {
                    append("\n\n").append(extraSystemContext.trim())
                }
                if (recentHist.isNotEmpty()) {
                    append("\n\n[Conversation Continuity: This is an ongoing conversation with ${recentHist.size} earlier messages. Pick up right where it left off, as if mid-conversation.]")
                }
                append(ChatReplyGuard.buildRecoveryDirective(okOutcomes))
            }

            var followReply = ""
            e.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(fallbackSys),
                    initialMessages = recentHist.map { saved ->
                        if (saved.fromUser) com.google.ai.edge.litertlm.Message.user(saved.text)
                        else com.google.ai.edge.litertlm.Message.model(saved.text)
                    },
                    thinkingConfig = ThinkingConfig(enableThinking = false),
                    samplerConfig = SamplerConfig(
                        topK = activeProfile?.topK ?: 40,
                        topP = (activeProfile?.topP ?: 0.95f).toDouble(),
                        temperature = (activeProfile?.temperature ?: 0.7f).toDouble()
                    ),
                    maxOutputToken = activeProfile?.maxTokens ?: 1024,
                    tools = emptyList()
                )
            ).use { fallbackConv ->
                val isImg = attachedPath.isNotBlank() && File(attachedPath).exists() && isImageAttachment
                val followFlow = if (isImg) {
                    fallbackConv.sendMessageAsync(Contents.of(Content.ImageFile(attachedPath), Content.Text(finalPrompt)))
                } else {
                    fallbackConv.sendMessageAsync(finalPrompt)
                }
                followFlow.collect { chunk ->
                    if (firstMs < 0) firstMs = System.currentTimeMillis() - t0
                    followReply += chunk.toString()
                    messages[replyIdx] = messages[replyIdx].copy(text = followReply.trim(), thinking = thought)
                }
            }
            followReply.trim() to firstMs
        } catch (fe: Throwable) {
            android.util.Log.w("ChatViewModel", "Post-tool fallback generation failed: ${fe.message}")
            "" to firstMs
        }
    }

    private suspend fun syncProjectNoteToPersonalProjects(title: String, content: String) {
        try {
            val cleanName = title.trim()
            if (cleanName.isBlank()) return
            val ppDao = database.personalProjectDao()
            val active = ppDao.getAllActive()
            val existing = active.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
            val shortSummary = content.lines()
                .map { it.trim().removePrefix("- ").removePrefix("* ").replace("**", "") }
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .takeLast(2)
                .joinToString(" • ")
                .take(180)
            if (existing != null) {
                ppDao.upsert(existing.copy(note = shortSummary.ifBlank { existing.note }))
            } else {
                ppDao.upsert(
                    com.dmgallery.campfire.nudge.PersonalProjectEntity(
                        id = java.util.UUID.randomUUID().toString(),
                        name = cleanName,
                        note = shortSummary,
                        scheduleDow = 6,
                        scheduleMinute = 18 * 60,
                        repeats = true,
                        scheduleEnabled = false,
                        createdAt = System.currentTimeMillis()
                    )
                )
            }
        } catch (t: Throwable) {
            android.util.Log.d("BackupScribe", "syncProjectNoteToPersonalProjects error: ${t.message}")
        }
    }

    private suspend fun renamePersonalProject(oldTitle: String, newTitle: String) {
        try {
            val cleanOld = oldTitle.trim()
            val cleanNew = newTitle.trim()
            if (cleanOld.isBlank() || cleanNew.isBlank() || cleanOld.equals(cleanNew, ignoreCase = true)) return
            val ppDao = database.personalProjectDao()
            val existing = ppDao.getAllActive().firstOrNull { it.name.equals(cleanOld, ignoreCase = true) }
            if (existing != null) {
                ppDao.upsert(existing.copy(name = cleanNew))
            }
        } catch (t: Throwable) {
            android.util.Log.d("BackupScribe", "renamePersonalProject error: ${t.message}")
        }
    }

    private suspend fun injectContextForChat(promptText: String, hasImageAttachment: Boolean = false): String {
        return try {
            val allNotes = kbEntryDao.getAllForKb(GENERAL_KB_ID)
            val baseBlock = KbUtils.buildInjectionBlock(allNotes, promptText)
            val activeChatProject = allNotes.firstOrNull {
                it.topic.equals("User Projects", ignoreCase = true) &&
                        currentChatId.isNotBlank() &&
                        it.data.contains(currentChatId)
            }

            val extraGuidance = buildString {
                if (activeChatProject != null) {
                    append("\n[Active Project Note for this Chat — \"${activeChatProject.title}\" [User Projects]:\n")
                    append(activeChatProject.content.take(700).trim()).append("\n]")
                }
            }
            (baseBlock + extraGuidance).trim()
        } catch (t: Throwable) {
            android.util.Log.d("Context", "injectContextForChat error: ${t.message}")
            ""
        }
    }

    private suspend fun runBackupScribe(
        userText: String,
        chatId: String,
        assistantMessageId: String,
        cleanReply: String,
        currentStats: String,
        thought: String,
        replyIdx: Int,
        attachedImagePath: String = "",
        chatTitle: String = ""
    ) {
        try {
            val allNotes = kbEntryDao.getAllForKb(GENERAL_KB_ID)

            // If the assistant already created/updated a note via KbTools during this turn,
            // sync any User Projects note to PersonalProjects and skip a redundant LLM call.
            if (turnModifiedNotes.isNotEmpty()) {
                for (modTitle in turnModifiedNotes.toList()) {
                    val note = allNotes.firstOrNull { it.title.equals(modTitle, ignoreCase = true) }
                    if (note != null && note.topic.equals("User Projects", ignoreCase = true)) {
                        syncProjectNoteToPersonalProjects(note.title, note.content)
                    }
                }
                return
            }

            val activeChatProject = allNotes.firstOrNull {
                it.topic.equals("User Projects", ignoreCase = true) &&
                        chatId.isNotBlank() &&
                        it.data.contains(chatId)
            }

            val existingTitlesStr = allNotes
                .sortedByDescending { it.updatedAt }
                .take(30)
                .joinToString(", ") { "${it.title} [${it.topic}]" }

            val categoriesList = KbTools.VALID_CATEGORIES.joinToString(", ")
            val activeProjectHint = if (activeChatProject != null) {
                val titleSrc = KbNotes.getTitleSource(activeChatProject)
                val canRetitle = titleSrc == "auto" && KbUtils.isGenericTitle(activeChatProject.title)
                val retitleHint = if (canRetitle) {
                    " Its current title is generic and auto-generated — if the user reveals who it's for, the address, or the build type, use action \"retitle\" with \"newTitle\" (e.g. \"Joel's House – New Build\")."
                } else ""
                "\nActive project note for this conversation: \"${activeChatProject.title}\" [User Projects].$retitleHint\nCurrent note content:\n${activeChatProject.content.take(800)}\n"
            } else if (chatTitle.isNotBlank() && !chatTitle.equals("New chat", ignoreCase = true)) {
                "\nCurrent conversation topic/title: \"$chatTitle\".\n"
            } else ""
            val titlesContext = if (existingTitlesStr.isNotBlank()) {
                "\nExisting notes (ONLY reuse an existing title if the user's message is clearly about that exact same topic/project): $existingTitlesStr\n"
            } else ""

            val scribeSysPrompt = """
                You are a selective Note Curator for the user's personal Knowledge Base.
                Categories allowed: $categoriesList.
                $activeProjectHint$titlesContext
                IMPORTANCE RUBRIC — What to SAVE:
                - Lasting personal facts, project/jobsite details, client/owner names, locations, scope, completed progress, measurements of the user's own build, dates, materials bought, next steps, and decisions the USER stated.
                What to NEVER SAVE (output []):
                - General reference material, building code tables, span charts, standard window/lumber sizes, or answers to general questions.
                - Project-specific answers or calculations unless the user explicitly asked to save them.
                - Greetings, small talk, or note-management commands ("change the title", "rename the note").

                Output ONLY a JSON array of objects. Each object has:
                - "action": "create" | "patch" | "retitle" | "delete"
                - "category": one of the allowed categories (use "User Projects" for any jobsite, build, or project).
                - "title": existing note title (for patch/retitle/delete) or new descriptive title (2-5 words, for create).
                - optional "newTitle": new specific title when action is "retitle".
                - optional "patches": array of {"section": "Overview"|"Progress"|"Specs & Decisions"|"Next Steps"|"Open Questions", "op": "add"|"replace"|"remove", "lines": ["..."]}
                - optional "status": "done"
                If nothing meets the importance rubric, output []. Output JSON only.
            """.trimIndent()

            var rawOut = ""
            val e = engine
            if (e != null) {
                val scribeInput = buildString {
                    if (attachedImagePath.isNotBlank()) {
                        append("[User attached a photo: ${File(attachedImagePath).name}]\n")
                    }
                    append("User message: $userText\n")
                    if (cleanReply.isNotBlank()) {
                        append("Assistant reply context: ${cleanReply.take(250)}")
                    }
                }
                engineMutex.withLock {
                    conversation?.close()
                    conversation = null
                    e.createConversation(
                        ConversationConfig(
                            systemInstruction = Contents.of(scribeSysPrompt),
                            thinkingConfig = ThinkingConfig(enableThinking = false),
                            samplerConfig = SamplerConfig(
                                topK = 20,
                                topP = 0.9,
                                temperature = 0.3
                            ),
                            maxOutputToken = 420
                        )
                    ).use { c ->
                        c.sendMessageAsync(scribeInput).collect { rawOut += it.toString() }
                    }
                }
            }

            android.util.Log.d("BackupScribe", "Curator result: $rawOut")
            val cleanJson = if (rawOut.contains("[") && rawOut.contains("]")) {
                "[" + rawOut.substringAfter("[").substringBeforeLast("]") + "]"
            } else ""

            val savedList = mutableListOf<String>()
            val extraMeta = buildMap {
                if (chatId.isNotBlank()) put("chatId", chatId)
                if (attachedImagePath.isNotBlank()) put("imagePath", attachedImagePath)
            }

            if (cleanJson.isNotBlank() && cleanJson != "[]") {
                val arr = runCatching { org.json.JSONArray(cleanJson) }.getOrNull() ?: org.json.JSONArray()
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val action = item.optString("action", "").trim().lowercase()
                    if (action == "none") continue

                    val rawCat = item.optString("category", "User Info")
                    val mappedCat = KbUtils.mapCategory(rawCat)
                    var title = item.optString("title", "").trim()
                    if (title.isBlank()) continue

                    if (mappedCat.equals("User Projects", ignoreCase = true)) {
                        if (activeChatProject != null && action != "create") {
                            title = activeChatProject.title
                        } else if (action != "create") {
                            val existingMatch = KbUtils.findExistingNote(allNotes, title)
                            if (existingMatch != null && !KbUtils.canReuseExistingProjectNote(
                                    existingTitle = existingMatch.title,
                                    existingData = existingMatch.data,
                                    currentChatId = chatId,
                                    contextText = "$userText\n$chatTitle"
                                )
                            ) {
                                val fallbackTitle = chatTitle.takeIf { it.isNotBlank() && !it.equals("New chat", ignoreCase = true) }
                                    ?: provisionalTitle(userText)
                                title = fallbackTitle
                            }
                        }
                    }

                    if (turnModifiedNotes.any { it.equals(title, ignoreCase = true) }) {
                        android.util.Log.d("BackupScribe", "Skipping '$title' — already modified by assistant tool this turn.")
                        continue
                    }

                    val existingNote = KbUtils.findExistingNote(allNotes, title)
                    val shouldDelete = action == "delete" || item.optBoolean("delete", false)
                    if (shouldDelete) {
                        if (existingNote != null && existingNote.topic.equals("To Do", ignoreCase = true)) {
                            kbEntryDao.delete(existingNote.id, GENERAL_KB_ID)
                            savedList.add("Deleted $title")
                        }
                        continue
                    }

                    // Handle retitle when allowed (only auto-generated generic titles)
                    val newTitle = item.optString("newTitle", "").trim()
                    var workingNote = existingNote
                    if ((action == "retitle" || newTitle.isNotBlank()) && workingNote != null && newTitle.isNotBlank()) {
                        val titleSource = KbNotes.getTitleSource(workingNote)
                        if (titleSource == "auto" && KbUtils.isGenericTitle(workingNote.title)) {
                            val oldTitle = workingNote.title
                            workingNote = KbNotes.renameEntry(
                                dao = kbEntryDao,
                                relationDao = relationDao,
                                kbId = GENERAL_KB_ID,
                                entry = workingNote,
                                newTitle = newTitle,
                                newTopic = workingNote.topic,
                                titleSource = "auto"
                            )
                            renamePersonalProject(oldTitle, workingNote.title)
                            savedList.add(workingNote.title)
                            title = workingNote.title
                            android.util.Log.d("BackupScribe", "Auto-retitled '$oldTitle' -> '${workingNote.title}'")
                        }
                    }

                    // Parse section patches (or fallback to legacy facts)
                    val patches = mutableListOf<KbUtils.SectionPatch>()
                    val patchesArr = item.optJSONArray("patches")
                    if (patchesArr != null) {
                        for (pIdx in 0 until patchesArr.length()) {
                            val pObj = patchesArr.optJSONObject(pIdx) ?: continue
                            val sec = pObj.optString("section", "Progress")
                            val op = pObj.optString("op", "add")
                            val linesArr = pObj.optJSONArray("lines")
                            val lines = mutableListOf<String>()
                            if (linesArr != null) {
                                for (lIdx in 0 until linesArr.length()) {
                                    val s = linesArr.optString(lIdx, "").trim()
                                    if (s.isNotBlank()) lines.add(s)
                                }
                            } else {
                                val single = pObj.optString("lines", "").trim()
                                if (single.isNotBlank()) lines.addAll(single.lines())
                            }
                            if (lines.isNotEmpty() || op.equals("replace", ignoreCase = true)) {
                                patches.add(KbUtils.SectionPatch(sec, op, lines))
                            }
                        }
                    }

                    if (patches.isNotEmpty()) {
                        val targetCat = workingNote?.topic ?: mappedCat
                        val mergedContent = KbUtils.applySectionPatches(
                            existingContent = workingNote?.content.orEmpty(),
                            patches = patches,
                            category = targetCat
                        )
                        if (mergedContent.isNotBlank()) {
                            val noteExtra = extraMeta + ("titleSource" to (if (workingNote != null) KbNotes.getTitleSource(workingNote) else "auto"))
                            val saved = KbNotes.saveFromText(
                                dao = kbEntryDao,
                                kbId = GENERAL_KB_ID,
                                id = workingNote?.id,
                                kind = targetCat,
                                title = workingNote?.title ?: title,
                                content = mergedContent,
                                pinned = workingNote?.pinned ?: false,
                                topic = targetCat,
                                extraData = noteExtra
                            )
                            savedList.add(saved.title)
                            if (targetCat.equals("User Projects", ignoreCase = true)) {
                                syncProjectNoteToPersonalProjects(saved.title, saved.content)
                            }
                        }
                        continue
                    }

                    // Legacy "facts" fallback if curator emitted facts instead of patches
                    var facts = when (val factsObj = item.opt("facts")) {
                        is org.json.JSONArray -> {
                            val list = mutableListOf<String>()
                            for (j in 0 until factsObj.length()) {
                                val s = factsObj.optString(j, "").trim()
                                if (s.isNotBlank()) list.add(s)
                            }
                            list.joinToString("\n")
                        }
                        is org.json.JSONObject -> {
                            val list = mutableListOf<String>()
                            for (k in factsObj.keys()) {
                                val v = factsObj.optString(k, "").trim()
                                if (v.isNotBlank()) list.add("$k: $v")
                            }
                            list.joinToString("\n")
                        }
                        is String -> factsObj.trim()
                        else -> ""
                    }

                    if (mappedCat.equals("User Projects", ignoreCase = true) && attachedImagePath.isNotBlank() && !facts.contains("photo", ignoreCase = true)) {
                        facts = "$facts\n- **Jobsite Photo**: Attached photo (${File(attachedImagePath).name})".trim()
                    }
                    val isDone = item.optString("status", "").equals("done", ignoreCase = true)
                    if (isDone) {
                        facts = if (facts.isNotBlank()) "$facts\nStatus: done" else "Status: done"
                    }

                    if (facts.isNotBlank()) {
                        val noteExtra = extraMeta + ("titleSource" to (if (workingNote != null) KbNotes.getTitleSource(workingNote) else "auto"))
                        val (ok, savedTitle) = KbTools.upsertNote(kbEntryDao, GENERAL_KB_ID, mappedCat, workingNote?.title ?: title, facts, noteExtra)
                        if (ok) {
                            savedList.add(savedTitle)
                            if (mappedCat.equals("User Projects", ignoreCase = true)) {
                                val latest = kbEntryDao.getAllForKb(GENERAL_KB_ID).firstOrNull { it.title.equals(savedTitle, ignoreCase = true) }
                                syncProjectNoteToPersonalProjects(savedTitle, latest?.content ?: facts)
                            }
                        }
                    }
                }
            }

            if (savedList.isNotEmpty()) {
                val distinctSaved = savedList.distinct()
                val newStats = (if (currentStats.isNotBlank()) "$currentStats\n" else "") +
                        "Saved note: ${distinctSaved.joinToString("; ")}"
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
        } catch (t: Throwable) {
            android.util.Log.d("BackupScribe", "Backup scribe error: ${t.message}")
        }
    }

    private suspend fun runCampaignScribe(
        campaignId: String,
        userPrompt: String,
        assistantReply: String
    ) {
        val e = engine ?: return
        try {
            val rosterBlock = storyRepository.buildScribeRosterBlock(campaignId)
            val skin = CampaignAliasResolver.getActiveSkin()
            val scribePrompt = DndConfig.scribePrompt(skin, rosterBlock)
            val userTurnInput = "PLAYER ACTION:\n$userPrompt\n\nDM NARRATION:\n$assistantReply\n\nRecord what changed in valid JSON schema with keys scene, hero, and notes:"

            var rawOut = ""
            engineMutex.withLock {
                try {
                    e.createConversation(
                        ConversationConfig(
                            systemInstruction = Contents.of(scribePrompt),
                            thinkingConfig = ThinkingConfig(enableThinking = false),
                            samplerConfig = SamplerConfig(
                                topK = DndConfig.SUMMARY.topK,
                                topP = DndConfig.SUMMARY.topP.toDouble(),
                                temperature = DndConfig.SUMMARY.temperature.toDouble()
                            ),
                            maxOutputToken = 350
                        )
                    ).use { c ->
                        kotlinx.coroutines.withTimeout(20000L) {
                            c.sendMessageAsync(userTurnInput).collect { rawOut += it.toString() }
                        }
                    }
                } catch (t: Throwable) {
                    android.util.Log.d("CampaignScribe", "Campaign scribe LLM call failed: ${t.message}")
                }
            }

            android.util.Log.d("CampaignScribe", "Campaign scribe raw result: $rawOut")
            val cleanJson = rawOut.trim()
            if (cleanJson.isNotBlank()) {
                val outcome = storyRepository.validateAndApplyScribeJson(
                    campaignId = campaignId,
                    rawScribeJson = cleanJson,
                    playerAction = userPrompt,
                    dmReply = assistantReply
                )
                android.util.Log.d("CampaignScribe", "Campaign scribe applied: ${outcome.appliedCount} changes")
            } else {
                storyRepository.syncMirror(campaignId)
            }
        } catch (t: Throwable) {
            android.util.Log.d("CampaignScribe", "Campaign scribe error: ${t.message}")
            try { storyRepository.syncMirror(campaignId) } catch (_: Throwable) {}
        }
    }

    private fun trimNarrationToTwoParagraphs(narration: String, maxWords: Int = 135): String {
        val paragraphs = narration.split(Regex("\n\\s*\n")).map { it.trim() }.filter { it.isNotBlank() }
        val keptParagraphs = if (paragraphs.size > 2) paragraphs.take(2) else paragraphs
        var combined = keptParagraphs.joinToString("\n\n")
        val words = combined.split(Regex("\\s+"))
        if (words.size > maxWords) {
            val truncated = words.take(maxWords).joinToString(" ")
            val lastSentenceEnd = maxOf(
                truncated.lastIndexOf(". "),
                truncated.lastIndexOf("! "),
                truncated.lastIndexOf("? "),
                truncated.lastIndexOf(".\""),
                truncated.lastIndexOf("!\""),
                truncated.lastIndexOf("?\"")
            )
            if (lastSentenceEnd > 60) {
                combined = truncated.substring(0, lastSentenceEnd + 1).trim()
            }
        }
        return combined
    }

    private var sendJob: Job? = null

    // Serializes every engine/conversation use (turn, rebuild, title, follow-up options).
    private val engineMutex = Mutex()

    fun stopGeneration() {
        sendJob?.cancel()
        sendJob = null
        busy = false
        status = "Stopped by user"
        DndLogger.logEvent("Generation stopped by user")
    }

    fun regenerateMessage(targetMsg: ChatMessage) {
        if (busy) return
        val idx = messages.indexOf(targetMsg)
        if (idx <= 0) return
        val prevUserIdx = (idx - 1 downTo 0).firstOrNull { messages[it].fromUser } ?: return
        val userMsg = messages[prevUserIdx]
        val chatId = currentChatId
        messages.removeAt(idx)
        messages.removeAt(prevUserIdx)
        scope.launch {
            runCatching {
                val dbMsgs = messageDao.observeForChat(chatId).first()
                dbMsgs.lastOrNull { !it.fromUser && it.text.contains("Tap to regenerate", ignoreCase = true) }
                    ?.let { messageDao.deleteById(it.id) }
                dbMsgs.lastOrNull { it.fromUser && it.text == userMsg.text }
                    ?.let { messageDao.deleteById(it.id) }
            }
            send(userMsg.text, userMsg.stats, userMsg.imagePath)
        }
    }

    fun send(text: String, rollCardStats: String = "", imagePath: String = pendingAttachmentPath.orEmpty()) {
        val currentAttachment = pendingAttachmentInfo
        clearPendingAttachment()
        val attachedPath = currentAttachment?.path ?: imagePath
        lastTurnAttachmentPath = attachedPath
        lastTurnUserPrompt = text

        // Check if a tool suggestion bubble should be offered for this prompt
        if (currentCampaignId == null && pendingToolSuggestion == null) {
            val suggestion = ToolIntentSuggester.suggestFor(text)
            if (suggestion != null) {
                pendingToolSuggestion = suggestion
            }
        }

        // Keep the displayed prompt in the user bubble clean
        val promptText = if (text.isBlank() && attachedPath.isNotBlank()) {
            "Please analyze this attached file."
        } else {
            text
        }
        if (busy || (promptText.isBlank() && attachedPath.isBlank())) return

        // Immediately cancel any running idle scribe so sending the next message is never blocked
        cancelScribeForSend()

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
            turnModifiedNotes.clear()
            turnToolOutcomes.clear()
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

                // Deterministic 3-tier TurnEngine path for schemaVersion >= 2 campaigns (including Cult Fixture)
                val v2State = storyDao.getState(campaignIdNow)
                if (v2State != null && v2State.schemaVersion >= 2 && !v2State.legacyMode) {
                    try {
                        val activeCampaign = campaignDao.getById(campaignIdNow)
                        if (activeCampaign != null) {
                            CampaignAliasResolver.loadFromBuildState(activeCampaign.id, activeCampaign.buildState)
                        }
                        val activeSkin = CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
                        val currentSheet = ensureSheet(campaignIdNow)
                        sheet = currentSheet

                        // Time advancement is handled once inside TurnEngine (movement via TieredMapEngine, search/wait via TurnEngine)
                        val recentSummary = messages.take((replyIdx - 1).coerceAtLeast(0))
                            .filter { m ->
                                m.text.isNotBlank() && !m.text.trim().startsWith("*You begin speaking")
                            }
                            .takeLast(2)
                            .joinToString("\n") { m ->
                                val speaker = if (m.fromUser) "You" else "DM"
                                val cleanSnippet = if (m.fromUser) {
                                    m.text.replace(Regex("\\s+"), " ").take(110)
                                } else if (m.stats == "ConversationCard") {
                                    com.dmgallery.campfire.dnd.ui.ArchivedConversationPayload.fromJsonString(m.text)?.summary
                                        ?: "Finished a conversation."
                                } else {
                                    // Prefer quoted dialogue from DM's last reply so scenic openers don't loop
                                    val quotes = Regex("\"([^\"]{8,120})\"").findAll(m.text).map { "\"${it.groupValues[1]}\"" }.toList()
                                    if (quotes.isNotEmpty()) quotes.joinToString(" ")
                                    else m.text.replace(Regex("\\s+"), " ").takeLast(120)
                                }
                                "$speaker: $cleanSnippet"
                            }
                        var streamError = false
                        val turnResult = com.dmgallery.campfire.dnd.TurnEngine(storyRepository).executeTurn(
                            campaignId = campaignIdNow,
                            playerInput = promptText,
                            skin = activeSkin,
                            sheet = currentSheet,
                            recentExchangeSummary = recentSummary,
                            llmSummarize = { sys, user -> runShortSummaryLlm(sys, user) }
                        ) { sysPrompt, turnPrompt ->
                            var rawOut = ""
                            try {
                                LlmEngineQueue.runExclusive {
                                    val e = ensureEngine()
                                    conversation?.close()
                                    conversation = null
                                    val sysTks = SentencePieceTokenEstimator.countTokens(sysPrompt)
                                    val turnTks = SentencePieceTokenEstimator.countTokens(turnPrompt)
                                    DndLogger.logTag("TOKEN_BUDGET", "sys=$sysTks turn=$turnTks tools=0 totalInput=${sysTks + turnTks} maxOut=${DndConfig.DM_PLAY.maxTokens} cap=${DndConfig.EFFECTIVE_PLAY_CONTEXT_CAP}")
                                    val genCfg = if (sysPrompt.startsWith("You are ")) DndConfig.NPC_CHAT else DndConfig.DM_PLAY
                                    kotlinx.coroutines.withTimeout(DndConfig.DM_TIMEOUT_MS) {
                                        e.createConversation(
                                            ConversationConfig(
                                                systemInstruction = Contents.of(sysPrompt),
                                                thinkingConfig = ThinkingConfig(enableThinking = false),
                                                samplerConfig = SamplerConfig(
                                                    topK = genCfg.topK,
                                                    topP = genCfg.topP.toDouble(),
                                                    temperature = genCfg.temperature.toDouble()
                                                ),
                                                maxOutputToken = genCfg.maxTokens
                                            )
                                        ).use { conv ->
                                            conv.sendMessageAsync(turnPrompt).collect { chunk ->
                                                rawOut += chunk.toString()
                                                val partial = BeatTextCleaner.clean(rawOut)
                                                messages[replyIdx] = messages[replyIdx].copy(text = partial)
                                            }
                                        }
                                    }
                                }
                            } catch (t: Throwable) {
                                streamError = true
                                android.util.Log.e("TurnEngine", "Narrator error: ${t.message}", t)
                            }
                            rawOut
                        }

                        val narrativeBody = turnResult.narrationText
                            .lines()
                            .filterNot { it.trim().matches(Regex("^\\d+\\.\\s+.*")) }
                            .joinToString("\n")
                            .trim()

                        val finalReplyBase = if (narrativeBody.length < 10 || streamError) {
                            val prefix = if (narrativeBody.isNotBlank()) "$narrativeBody\n\n" else ""
                            "${prefix}Reply cut short. Tap to regenerate.".trim()
                        } else {
                            narrativeBody
                        }
                        val finalReply = listOfNotNull(
                            finalReplyBase,
                            turnResult.conversationEndNotice?.takeIf { it.isNotBlank() }?.let { "*$it*" },
                            turnResult.npcInitiatedApproach?.takeIf { it.isNotBlank() }?.let { "*$it*" }
                        ).joinToString("\n\n")

                        val finalStats = when {
                            narrativeBody.length < 10 || streamError -> "Tap to regenerate"
                            !turnResult.speakerName.isNullOrBlank() -> "Speaker:${turnResult.speakerName}"
                            else -> turnResult.rollCardStats.ifBlank { "TurnEngine" }
                        }
                        activeConversationNpcName = turnResult.activeConversationNpcName
                        presentSceneNpcs = storyRepository.getPresentNpcsAtCurrentLocation(campaignIdNow)
                        refreshAuthorityLockoutBanner(campaignIdNow)

                        if (turnResult.interactionMode == ChatInteractionMode.CONVERSATION && !turnResult.speakerName.isNullOrBlank()) {
                            // Player-initiated conversation: keep main D&D narration chat clean, open separate expandable Conversation Card!
                            val npcName = turnResult.speakerName
                            val briefNarration = "*You begin speaking with $npcName.*"
                            messages[replyIdx] = messages[replyIdx].copy(text = briefNarration, stats = "TurnEngine", debugPrompt = turnResult.debugPrompt)
                            messageDao.save(MessageEntity(userMessageId, chatId, fromUser = true, text = promptText, stats = rollCardStats, imagePath = attachedPath, createdAt = now))
                            messageDao.save(MessageEntity(assistantMessageId, chatId, fromUser = false, text = briefNarration, stats = "TurnEngine", createdAt = now + 1))

                            conversationBubbles.clear()
                            if (!NpcConversationEngine.isPureApproachAction(promptText)) {
                                conversationBubbles.add(com.dmgallery.campfire.dnd.ui.ConversationBubble(true, "You", promptText))
                            }
                            conversationBubbles.add(com.dmgallery.campfire.dnd.ui.ConversationBubble(false, npcName, finalReplyBase, debugPrompt = turnResult.debugPrompt))
                            conversationCardExpanded = true
                        } else {
                            messages[replyIdx] = messages[replyIdx].copy(text = finalReply, stats = finalStats, debugPrompt = turnResult.debugPrompt)
                            messageDao.save(MessageEntity(userMessageId, chatId, fromUser = true, text = promptText, stats = rollCardStats, imagePath = attachedPath, createdAt = now))
                            messageDao.save(MessageEntity(assistantMessageId, chatId, fromUser = false, text = finalReply, stats = finalStats, createdAt = now + 1))

                            // If an NPC initiated conversation (app-side rule or [[TALK:npc_id]]), open the separate Conversation Card with their opening line!
                            if (!turnResult.npcInitiatedOpeningLine.isNullOrBlank() && !turnResult.activeConversationNpcName.isNullOrBlank()) {
                                conversationBubbles.clear()
                                conversationBubbles.add(
                                    com.dmgallery.campfire.dnd.ui.ConversationBubble(
                                        fromUser = false,
                                        speakerName = turnResult.activeConversationNpcName,
                                        text = turnResult.npcInitiatedOpeningLine,
                                        debugPrompt = turnResult.npcInitiatedDebugPrompt
                                    )
                                )
                                conversationCardExpanded = true
                            }

                            // Step 3(e): Lightweight post-turn Scribe for narrative location_events only (strictly validated; never changes clue status or moves NPCs)
                            if (!streamError && finalReplyBase.length >= 20 && turnResult.interactionMode == ChatInteractionMode.NARRATION) {
                                scope.launch {
                                    runCatching {
                                        val stNow = storyRepository.storyDao.getState(campaignIdNow)
                                        val curLocNow = stNow?.currentLocationId?.let { cidLoc ->
                                            storyRepository.storyDao.getLocations(campaignIdNow).firstOrNull { it.id == cidLoc }
                                        }
                                        if (curLocNow != null) {
                                            val scribeSys = "Extract ONLY lasting physical/narrative changes to the current location as JSON: {\"location_events\":[{\"location_id\":\"${curLocNow.id}\",\"text\":\"...\"}]}. If nothing lasting changed, output {\"location_events\":[]}. Never mention clues or move NPCs."
                                            val scribeUser = "Location: ${curLocNow.name} (${curLocNow.id})\nAction: $promptText\nNarration: $finalReplyBase"
                                            val rawScribe = runShortSummaryLlm(scribeSys, scribeUser)
                                            if (rawScribe.isNotBlank()) {
                                                storyRepository.applyScribeLocationEvents(
                                                    campaignId = campaignIdNow,
                                                    rawScribeJson = rawScribe,
                                                    turnNumber = messages.size
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        storyRepository.getCharacterSheet(campaignIdNow)?.let { sheet = it }
                        if (turnResult.combatTriggered) {
                            val allNotes = kbEntryDao.getAllForKb(campaignKbId(campaignIdNow))
                            val enemyName = turnResult.encounterEnemyRole ?: activeSkin.defaultMinionName()
                            val sceneInfo = extractSceneAndNpcStats(allNotes, sheet?.level ?: 1)
                            val wasActive = combatState.active
                            if (!wasActive) takeCombatSnapshot()
                            combatState = CombatEngine.startOrUpdateCombat(
                                currentState = combatState,
                                encounterPairs = listOf(enemyName to 1),
                                npcStatsMap = sceneInfo.third,
                                namedNpcList = allNotes.map { it.title },
                                sceneLocation = sceneInfo.first,
                                sceneDescription = sceneInfo.second,
                                playerLevel = sheet?.level ?: 1
                            )
                            if (!wasActive && combatState.active && sheet != null) {
                                val opened = CombatTurns.openCombat(combatState, turnState, sheet!!)
                                combatState = opened.combat
                                turnState = opened.turn
                                sheet = opened.sheet
                            }
                        }
                        storyRepository.syncMirror(campaignIdNow)
                        NestedArcGenerator.prefetchUpcomingCrawlBetweenTurns(
                            scope = scope,
                            repo = storyRepository,
                            campaignId = campaignIdNow,
                            skin = activeSkin
                        ) { sysP, usrP ->
                            var out = ""
                            val e = ensureEngine()
                            e.createConversation(
                                ConversationConfig(
                                    systemInstruction = Contents.of(sysP),
                                    thinkingConfig = ThinkingConfig(enableThinking = false),
                                    samplerConfig = SamplerConfig(topK = 40, topP = 0.9, temperature = 0.7),
                                    maxOutputToken = DndConfig.BUILD_CRAWL.maxTokens
                                )
                            ).use { c ->
                                c.sendMessageAsync(usrP).collect { chunk -> out += chunk.toString() }
                            }
                            out
                        }
                    } finally {
                        busy = false
                    }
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
                    sceneDescription = extractSceneAndNpcStats(allNotes, sheet?.level ?: 1).second,
                    playerLevel = sheet?.level ?: 1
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
            var kbSystemContext = ""

            if (campaignIdNow == null) {
                kbSystemContext = injectContextForChat(promptText, attachedPath.isNotBlank())
            }

            synchronized(kiwixSources) { kiwixSources.clear() }
            if (campaignIdNow != null) {
                finalPrompt = buildCampaignTurnPrompt(
                    campaignIdNow = campaignIdNow,
                    promptText = promptText,
                    userMessageId = userMessageId,
                    assistantMessageId = assistantMessageId
                )
            }

            // Inject context-safe attachment context without confusing vision turns with PDF tool instructions
            if (currentAttachment != null) {
                val isPhotoOnly = currentAttachment.isImage &&
                        currentAttachment.structuredOverview.isBlank() &&
                        currentAttachment.extractedText.isBlank()
                val attDocBlock = if (isPhotoOnly) {
                    buildString {
                        append("\n\n[ATTACHED PHOTO CONTEXT]\n")
                        append("The user attached a photo (${currentAttachment.originalName}). ")
                        append("Examine the visual details in the image alongside the user's message and respond directly to their progress or question.\n")
                        append("[END ATTACHED PHOTO CONTEXT]\n\n")
                    }
                } else {
                    buildString {
                        append("\n\n[ATTACHED FILE CONTEXT]\n")
                        append("File Name: ${currentAttachment.originalName}\n")
                        append("File Path: ${currentAttachment.path}\n")
                        append("Type & Size: ${currentAttachment.summary} (${currentAttachment.sizeBytes / 1024} KB)\n")
                        if (currentAttachment.structuredOverview.isNotBlank()) {
                            append("Overview:\n${currentAttachment.structuredOverview}\n")
                        } else if (currentAttachment.extractedText.isNotBlank()) {
                            val textPreview = currentAttachment.extractedText.lines().take(20).joinToString("\n").take(800)
                            append("Extracted Text Preview:\n$textPreview\n")
                        }
                        if (!currentAttachment.isImage) {
                            append("To read more of this document without filling the context window, call readDocument(filePath = \"${currentAttachment.path}\", pageNumber = X) or searchDocumentText(filePath = \"${currentAttachment.path}\", query = \"...\").\n")
                        }
                        append("[END ATTACHED FILE CONTEXT]\n\n")
                    }
                }
                finalPrompt = "$attDocBlock$finalPrompt"
            }

            var retryCount = 0
            var needsRetry = false
            var finalCleanReply = ""
            var finalThought = ""
            var finalStats = ""
            var isNewChat = false

            val isDndTurn = (campaignIdNow != null || currentProfileId == DM_PROFILE_ID)
            val gatedTools = if (campaignIdNow == null) {
                ToolGate.selectTools(
                    userMessage = promptText,
                    profile = activeProfile,
                    hasAttachment = attachedPath.isNotBlank() || docToolsChatId == chatId
                )
            } else emptySet()
            var combinedExtraContext = kbSystemContext
            var activeSessionNotesForTurn = currentSessionNotes

            // One engine at a time: turns, retries and follow-up option calls are serialized.
            engineMutex.withLock {
            do {
                needsRetry = false
                var reply = ""
                var thought = ""
                var turnException: Throwable? = null

                try {
                    var historyCountBeforeTurn = 0
                    val e = ensureEngine()
                    if (retryCount == 0 || conversation == null) {
                        conversation?.close()
                        val savedMessages = messageDao.observeForChat(chatId).first()
                            .filter { it.id != userMessageId && it.id != assistantMessageId && it.text.isNotBlank() }
                        historyCountBeforeTurn = savedMessages.size

                        if (campaignIdNow == null && retryCount == 0) {
                            val chatBefore = chatDao.getById(chatId)
                            activeSessionNotesForTurn = (chatBefore?.sessionNotes?.ifBlank { currentSessionNotes } ?: currentSessionNotes).trim()
                            val retrieval = runDynamicRetrieval(
                                e = e,
                                userMessage = promptText,
                                sessionNotes = activeSessionNotesForTurn,
                                activeProfile = activeProfile
                            )
                            if (retrieval.sources.isNotEmpty()) {
                                synchronized(kiwixSources) { kiwixSources.addAll(retrieval.sources) }
                            }
                            combinedExtraContext = listOf(kbSystemContext, retrieval.contextBlock)
                                .filter { it.isNotBlank() }
                                .joinToString("\n\n")
                        }

                        conversation = newConversation(
                            e = e,
                            history = savedMessages,
                            extraSystemContext = combinedExtraContext,
                            gatedTools = gatedTools
                        )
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
                    isNewChat = existing == null || existing.title == "New chat" || existing.title.isBlank()
                    chatDao.save(
                        ChatEntity(
                            id = chatId,
                            title = if (isNewChat) provisionalTitle(promptText) else existing?.title ?: provisionalTitle(promptText),
                            profileId = currentProfileId,
                            createdAt = existing?.createdAt ?: now,
                            updatedAt = System.currentTimeMillis(),
                            campaignId = existing?.campaignId ?: currentCampaignId,
                            summary = existing?.summary ?: "",
                            summarizedUpTo = existing?.summarizedUpTo ?: 0L,
                            sessionNotes = existing?.sessionNotes ?: currentSessionNotes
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
                            val isImg = attachedPath.isNotBlank() && File(attachedPath).exists() && (currentAttachment?.isImage != false && com.dmgallery.campfire.files.FileProcessor.isImageFile(File(attachedPath).name, ""))
                            val msgFlow = if (isImg) {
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

                                if (displayReply.length >= 40) {
                                    val isRep = RepetitionGuard.hasRepetition(displayReply)
                                    val isNear = if (isDndTurn) RepetitionGuard.isNearIdentical(displayReply, previousDmReply) else false
                                    val isOverlap = if (isDndTurn && displayReply.length >= 150) RepetitionGuard.hasLongTextOverlap(displayReply, previousDmTexts, 220) else false

                                    if (isRep || isNear || isOverlap) {
                                        val first300 = displayReply.take(300)
                                        val matchedIndex = if (isNear) {
                                            previousDmMessages.lastIndex
                                        } else if (isOverlap) {
                                            previousDmMessages.indexOfLast { msg -> RepetitionGuard.hasLongTextOverlap(displayReply, listOf(msg.text), 220) }
                                        } else -1

                                        val matchedMsg = if (matchedIndex in previousDmMessages.indices) previousDmMessages[matchedIndex] else null
                                        val matchedSnippet = matchedMsg?.text?.take(200).orEmpty()

                                        if (isDndTurn) {
                                            DndLogger.logEvent("Guardrail tripped [attempt length=${displayReply.length} rep=$isRep near=$isNear overlap=$isOverlap]:\nFirst 300: \"$first300\"\nMatched msg index: $matchedIndex\nMatched snippet: \"$matchedSnippet\"")
                                        } else {
                                            android.util.Log.w("ChatViewModel", "Guardrail tripped [attempt length=${displayReply.length} rep=$isRep]:\nFirst 300: \"$first300\"")
                                        }

                                        reply = RepetitionGuard.trimRunaway(displayReply)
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
                        } else if (!isDndTurn && e !is CancellationException) {
                            // Capture tool-parse / tool-execution exceptions for silent clean-history recovery
                            android.util.Log.w("ChatViewModel", "General chat turn exception captured for guard: ${e.message}")
                            turnException = e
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

                    // Phase 1A: Structural-first guard (exception, malformed call, EMPTY/ERROR tool, blank),
                    // then short apology/deflection check. Silent single retry with failed turn dropped & no tools.
                    if (!needsRetry && !isDndTurn) {
                        val outcomesSnapshot = synchronized(turnToolOutcomes) { turnToolOutcomes.toList() }
                        val verdict = ChatReplyGuard.evaluate(
                            rawReply = reply,
                            cleanReply = cleanReply,
                            thrownException = turnException,
                            toolOutcomes = outcomesSnapshot,
                            toolsWereAttached = gatedTools.isNotEmpty()
                        )
                        if (verdict.shouldRetry) {
                            android.util.Log.w("ChatViewModel", "ChatReplyGuard triggered retry (structural=${verdict.structural}): ${verdict.reason}")
                            val okOutcomes = outcomesSnapshot.filter { it.status == ToolCallStatus.OK }
                            val (followReply, firstMs) = generatePostToolFallback(
                                e = e,
                                chatId = chatId,
                                userMessageId = userMessageId,
                                assistantMessageId = assistantMessageId,
                                activeProfile = activeProfile,
                                attachedPath = attachedPath,
                                isImageAttachment = currentAttachment?.isImage != false && com.dmgallery.campfire.files.FileProcessor.isImageFile(File(attachedPath).name, ""),
                                finalPrompt = finalPrompt,
                                replyIdx = replyIdx,
                                thought = thought,
                                t0 = t0,
                                currentFirst = first,
                                extraSystemContext = combinedExtraContext,
                                sessionNotes = activeSessionNotesForTurn,
                                okOutcomes = okOutcomes
                            )
                            if (firstMs >= 0) first = firstMs
                            if (followReply.isNotBlank()) {
                                cleanReply = followReply
                                synchronized(kiwixSources) {
                                    kiwixSources.add("Recovered (tool failed: ${verdict.failedToolName ?: "tool"})")
                                }
                            }
                        }
                    }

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
                            sceneDescription = extractSceneAndNpcStats(allNotes, sheet?.level ?: 1).second,
                            playerLevel = sheet?.level ?: 1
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
                        if (kiwixSources.isEmpty()) "" else kiwixSources.distinct().joinToString("\n")
                    }

                    var stats = "first text $first ms, total $total ms" +
                            if (sourcesNote.isNotBlank()) "\n$sourcesNote" else ""

                    val parsedDM = DmReplyParser.parse(cleanReply)
                    if (isDndTurn) {
                        parsedDM.unrecognizedBrackets.distinct().forEach {
                            DndLogger.logEvent("Unrecognized skill bracket: $it")
                        }
                    }

                    if (cleanReply.length < 20 && parsedDM.pendingRoll == null) {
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
                            if (isDndTurn) {
                                DndLogger.logEvent("Automatic retry starting with T+0.1, K-10")
                            } else {
                                android.util.Log.d("ChatViewModel", "Automatic retry starting with T+0.15, K-10")
                            }
                            conversation?.close()
                            val baseTemp = if (isDndTurn) DndConfig.DM_PLAY.temperature else (activeProfile?.temperature ?: 0.7f)
                            val baseTopK = if (isDndTurn) DndConfig.DM_PLAY.topK else (activeProfile?.topK ?: 40)
                            val baseTopP = if (isDndTurn) DndConfig.DM_PLAY.topP else (activeProfile?.topP ?: 0.95f)
                            val baseMaxTokens = if (isDndTurn) DndConfig.DM_PLAY.maxTokens else (activeProfile?.maxTokens ?: 1024)
                            val baseThinking = if (isDndTurn) DndConfig.DM_PLAY.thinking else (activeProfile?.thinkingEnabled ?: false)
                            val retryConfig = GenSettings(
                                temperature = (baseTemp + 0.15f).coerceAtMost(1.2f),
                                topK = (baseTopK - 10).coerceAtLeast(10),
                                topP = baseTopP,
                                maxTokens = baseMaxTokens,
                                thinking = baseThinking
                            )
                            val savedMsgs = messageDao.observeForChat(chatId).first()
                            val msgsForRetry = savedMsgs.filter { it.id != assistantMessageId }
                            finalPrompt += "\n\nStart fresh with new wording."
                            conversation = newConversation(e, msgsForRetry, currentProfileId, retryConfig)
                        }
                    }

                    if (isDndTurn && !needsRetry && cleanReply.isNotBlank() && !cleanReply.contains("Reply cut short")) {
                        // Enforce max 2 paragraphs on DM narration for crisp pacing and length
                        val postParsed = DmReplyParser.parse(cleanReply)
                        if (postParsed.narration.isNotBlank()) {
                            val trimmedNarr = trimNarrationToTwoParagraphs(postParsed.narration, 135)
                            if (trimmedNarr != postParsed.narration) {
                                cleanReply = trimmedNarr
                            }
                        }
                    }

                    if (!isDndTurn) {
                        cleanReply = KbUtils.stripLeadingGreeting(cleanReply, historyCountBeforeTurn > 0)
                        // Keep clarifying-question CLARIFY: marker sheet working even when ChatClarificationTools is gated off
                        val extractedClarify = ChatClarificationTools.extractClarifyMarkers(cleanReply)
                        if (extractedClarify.hadMarkers && extractedClarify.cleanedText.isNotBlank()) {
                            cleanReply = extractedClarify.cleanedText
                        }
                        if (extractedClarify.questions.isNotEmpty()) {
                            cleanReply = extractedClarify.cleanedText.ifBlank {
                                "Quick follow-up so I can narrow this down:"
                            }
                            withContext(Dispatchers.Main) {
                                pendingClarifyRequest = ChatClarifyRequest(
                                    questionSet = com.dmgallery.campfire.estimator.QuestionSet(
                                        questions = extractedClarify.questions,
                                        intro = "Quick follow-up details."
                                    ),
                                    onAnswered = {}
                                )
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
            conversation?.close()
            conversation = null
            }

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

                    if (campaignIdNow != null) {
                        val finishedState = storyDao.getState(campaignIdNow)
                        if (finishedState != null) {
                            val finishedFlags = runCatching { JSONObject(finishedState.flags) }.getOrNull() ?: JSONObject()
                            finishedFlags.remove("pendingTurn")
                            storyDao.saveState(finishedState.copy(flags = finishedFlags.toString()))
                        }
                    }

                    val parsedDM = DmReplyParser.parse(finalCleanReply)
                    val capturePromptText = promptText
                    val captureCleanReply = finalCleanReply
                    val captureStats = finalStats
                    val captureThought = finalThought
                    val captureChatId = chatId
                    val captureAssistantId = assistantMessageId
                    val captureReplyIdx = replyIdx
                    val captureCampaignId = campaignIdNow
                    val captureAttachedPath = attachedPath
                    val captureIsNewChat = isNewChat

                    // Release busy flag so the UI is responsive while title + scribe run sequentially on engineMutex
                    busy = false

                    // Phase 3: Enqueue idle-only user-message-only Session Facts scribe (never blocks next send)
                    if (captureCampaignId == null && activeProfile?.sessionNotesEnabled != false) {
                        enqueueSessionFactsScribe(captureChatId, userMessageId, capturePromptText)
                    }

                    scope.launch(Dispatchers.IO) {
                        try {
                            var resolvedChatTitle = chatDao.getById(captureChatId)?.title.orEmpty()
                            if (captureIsNewChat) {
                                val firstUserText = messageDao.observeForChat(captureChatId).first()
                                    .firstOrNull { it.fromUser }?.text?.ifBlank { null } ?: text
                                val generatedTitle = generateTitle(firstUserText, captureCleanReply)
                                if (generatedTitle.isNotBlank()) {
                                    resolvedChatTitle = generatedTitle
                                    chatDao.getById(captureChatId)?.let { chatDao.save(it.copy(title = generatedTitle)) }
                                }
                            }

                            if (captureCampaignId == null && activeProfile?.toolsEnabled != false && captureCleanReply.isNotBlank() && !captureCleanReply.contains("Reply cut short")) {
                                if (KbUtils.shouldRunNoteCurator(capturePromptText, captureAttachedPath.isNotBlank())) {
                                    runBackupScribe(
                                        userText = capturePromptText,
                                        chatId = captureChatId,
                                        assistantMessageId = captureAssistantId,
                                        cleanReply = captureCleanReply,
                                        currentStats = captureStats,
                                        thought = captureThought,
                                        replyIdx = captureReplyIdx,
                                        attachedImagePath = captureAttachedPath,
                                        chatTitle = resolvedChatTitle
                                    )
                                } else {
                                    android.util.Log.d("BackupScribe", "Skip backup scribe: short message or pure question.")
                                }
                            }

                            if (captureCampaignId != null) {
                                runCampaignScribe(captureCampaignId, capturePromptText, captureCleanReply)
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

                busy = false

                val voiceId = activeChatVoiceOverride ?: getVoiceForProfile(currentProfileId)
                val autoSpeak = activeChatAutoSpeakOverride ?: getAutoSpeakForProfile(currentProfileId)
                if (autoSpeak && voiceId != "disabled" && finalCleanReply.isNotBlank()) {
                    withContext(Dispatchers.Main) {
                        speakMessage(finalCleanReply, voiceId)
                    }
                }

                // Check for deferred image generation request
                val deferredImageReq = pendingImageGenPrompt
                pendingImageGenPrompt = null
                if (deferredImageReq != null) {
                    val (imagePrompt, _) = deferredImageReq
                    generateAndSaveImage(imagePrompt, chatId)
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

    /** Short interim title from the first entry: keywords only, never the whole message. */
    private fun provisionalTitle(text: String): String {
        val stop = setOf(
            "a", "an", "the", "how", "do", "does", "i", "can", "you", "to", "my", "me", "is", "are",
            "was", "what", "why", "when", "where", "of", "for", "on", "in", "it", "this", "that",
            "with", "about", "please", "help", "should", "would", "could", "if", "and", "or", "but",
            "be", "have", "has", "not", "from", "at", "as", "by", "we", "they", "he", "she"
        )
        val words = text.replace(Regex("\\s+"), " ").trim().split(' ').filter { it.isNotBlank() }
        val cleaned = words.map { w -> w.filter { ch -> ch.isLetterOrDigit() } }.filter { it.isNotEmpty() }
        val keywords = cleaned.filter { it.lowercase() !in stop }
        val picked = (if (keywords.isEmpty()) cleaned else keywords).take(4)
        if (picked.isEmpty()) return "New chat"
        val title = picked.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        return if (title.length > 48) title.take(48).trimEnd() else title
    }

    private suspend fun generateTitle(userText: String, reply: String): String {
        val e = engine ?: return ""
        return try {
            engineMutex.withLock {
                conversation?.close()
                conversation = null
                e.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(
                            "You write short chat titles. Reply with ONLY a concise title of 2 to 4 words. " +
                                    "No quotes and no ending punctuation."
                        ),
                        thinkingConfig = ThinkingConfig(enableThinking = false)
                    )
                ).use { c ->
                    var out = ""
                    c.sendMessageAsync(
                        "User: ${userText.take(300)}\nAssistant: ${reply.take(300)}\n\nTitle:"
                    ).collect { out += it.toString() }
                    val line = out.trim().trim('"', '\'', '.', '*', '#').lines().firstOrNull()?.trim() ?: ""
                    val words = line.split(Regex("\\s+")).filter { it.isNotBlank() }
                    if (words.isNotEmpty()) words.take(4).joinToString(" ") else ""
                }
            }
        } catch (t: Throwable) {
            android.util.Log.w("ChatTitle", "Title generation failed: ${t.message}")
            ""
        }
    }

    fun newChat(inCampaign: Boolean = false) {
        if (busy) return
        busy = true

        scope.launch {
            val newId = java.util.UUID.randomUUID().toString()
            try {
                val stayInCampaign = inCampaign && currentCampaignId != null
                if (!stayInCampaign && currentCampaignId != null) {
                    currentCampaignId = null
                    currentProfileId = "general"
                }

                // Clear on the main thread so the screen switches at once. No chat row is
                // written here: the row is created by send() together with the first message,
                // so tapping New Chat can never leave an empty chat in recents.
                withContext(Dispatchers.Main.immediate) {
                    currentChatId = newId
                    currentSessionNotes = ""
                    messages.clear()
                    activeChatPromptOverride = null
                    activeChatProfileOverride = null
                    activeChatVoiceOverride = null
                    activeChatVoiceSpeedOverride = null
                    activeChatAutoSpeakOverride = null
                    status = ""
                }

                val e = engine ?: ensureEngine()
                val fresh = newConversation(e)
                withContext(Dispatchers.Main.immediate) {
                    conversation?.close()
                    conversation = fresh
                }
            } catch (t: Throwable) {
                status = "Could not start a new chat: ${t.message}"
            } finally {
                busy = false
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

                val e = ensureEngine()
                conversation?.close()
                conversation = newConversation(e, savedMessages, profile.id)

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

    fun updateActiveChatSessionSettings(
        customPrompt: String?,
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
        kbEnabled: Boolean,
        voice: String? = null,
        voiceSpeed: Float? = null,
        autoSpeak: Boolean? = null,
        contactsEnabled: Boolean? = null,
        phoneToolsEnabled: Boolean? = null,
        imageGenEnabled: Boolean? = null,
        musicGenEnabled: Boolean? = null
    ) {
        scope.launch {
            val baseProfile = activeChatProfileOverride
                ?: profiles.firstOrNull { it.id == currentProfileId }
                ?: profileDao.getById(currentProfileId)
                ?: return@launch
            try {
                val updated = baseProfile.copy(
                    systemPrompt = customPrompt ?: baseProfile.systemPrompt,
                    temperature = temperature,
                    topK = topK,
                    topP = topP,
                    maxTokens = maxTokens,
                    contextWindowSize = contextWindowSize,
                    thinkingEnabled = thinkingEnabled,
                    mtpEnabled = mtpEnabled,
                    toolsEnabled = true,
                    webSearchEnabled = webSearchEnabled,
                    kiwixEnabled = kiwixEnabled,
                    smartSearchEnabled = kiwixEnabled,
                    kiwixCategories = kiwixCategories,
                    kbEnabled = true,
                    contactsEnabled = contactsEnabled ?: baseProfile.contactsEnabled,
                    phoneToolsEnabled = phoneToolsEnabled ?: baseProfile.phoneToolsEnabled,
                    imageGenEnabled = imageGenEnabled ?: baseProfile.imageGenEnabled,
                    musicGenEnabled = musicGenEnabled ?: baseProfile.musicGenEnabled
                )
                // DO NOT save to profileDao: session-only for this active chat!
                activeChatProfileOverride = updated
                activeChatPromptOverride = customPrompt
                if (voice != null) activeChatVoiceOverride = voice
                if (voiceSpeed != null) activeChatVoiceSpeedOverride = voiceSpeed
                if (autoSpeak != null) activeChatAutoSpeakOverride = autoSpeak

                val e = ensureEngine()
                val savedMessages = messageDao.observeForChat(currentChatId).first()
                conversation?.close()
                conversation = newConversation(
                    e = e,
                    history = savedMessages,
                    profileId = updated.id,
                    promptOverride = customPrompt,
                    profileOverride = updated
                )
                status = "Session settings applied"
            } catch (t: Throwable) {
                status = "Could not update session settings: ${t.message}"
            }
        }
    }

    /** Whether reasoning is currently on for the active persona/session (drives the top-bar brain icon). */
    val thinkingOn: Boolean
        get() = (activeChatProfileOverride ?: profiles.firstOrNull { it.id == currentProfileId })?.thinkingEnabled ?: true

    /** Flips thinking for the active persona, persists it, and rebuilds the conversation with the new setting. */
    fun toggleThinking() {
        if (busy) return
        scope.launch {
            val base = activeChatProfileOverride
                ?: profiles.firstOrNull { it.id == currentProfileId }
                ?: profileDao.getById(currentProfileId)
                ?: return@launch
            val updated = base.copy(thinkingEnabled = !base.thinkingEnabled)
            try {
                if (activeChatProfileOverride != null) activeChatProfileOverride = updated
                profileDao.getById(currentProfileId)?.let {
                    profileDao.save(it.copy(thinkingEnabled = updated.thinkingEnabled))
                }
                val e = ensureEngine()
                val savedMessages = messageDao.observeForChat(currentChatId).first()
                engineMutex.withLock {
                    conversation?.close()
                    conversation = newConversation(
                        e = e,
                        history = savedMessages,
                        profileId = updated.id,
                        promptOverride = activeChatPromptOverride,
                        profileOverride = updated
                    )
                }
                status = if (updated.thinkingEnabled) "Thinking on" else "Thinking off"
            } catch (t: Throwable) {
                status = "Could not toggle thinking: ${t.message}"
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

                val e = ensureEngine()
                val savedMessages = messageDao.observeForChat(currentChatId).first()
                conversation?.close()
                conversation = newConversation(e, savedMessages, updated.id)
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

                                Do not add any other sections. Write the system prompt
                                as a short, natural paragraph (under 120 words) that
                                describes who the assistant is, how it talks, and what
                                it helps with. Describe the behavior you want in
                                positive terms instead of listing prohibitions, and aim
                                for a warm, conversational voice.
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
        profileContactsDraft = false
        profilePhoneToolsDraft = true
        profileImageGenDraft = false
        profileMusicGenDraft = false
        profileSessionNotesEnabledDraft = true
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
        // DM personas are managed by the campaign flow and are not user-editable.
        if (profile.id == DM_PROFILE_ID || profile.id == HELPER_PROFILE_ID) return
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
        profileContactsDraft = profile.contactsEnabled
        profilePhoneToolsDraft = profile.phoneToolsEnabled
        profileImageGenDraft = profile.imageGenEnabled
        profileMusicGenDraft = profile.musicGenEnabled
        profileSessionNotesEnabledDraft = profile.sessionNotesEnabled
        profileTemperatureDraft = profile.temperature
        profileTopKDraft = profile.topK
        profileTopPDraft = profile.topP
        profileMaxTokensDraft = profile.maxTokens
        profileContextWindowDraft = profile.contextWindowSize
        profileEditorOpen = true
        profileKiwixEnabledDraft = profile.smartSearchEnabled || profile.kiwixEnabled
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
            profileContactsDraft = false
            profilePhoneToolsDraft = true
            profileImageGenDraft = false
            profileMusicGenDraft = false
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
                    toolsEnabled = true,
                    webSearchEnabled = profileWebSearchEnabledDraft,
                    kbEnabled = true,
                    smartSearchEnabled = profileKiwixEnabledDraft,
                    contactsEnabled = profileContactsDraft,
                    phoneToolsEnabled = profilePhoneToolsDraft,
                    imageGenEnabled = profileImageGenDraft,
                    musicGenEnabled = profileMusicGenDraft,
                    sessionNotesEnabled = profileSessionNotesEnabledDraft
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

                val e = ensureEngine()
                val savedMessages = messageDao.observeForChat(currentChatId).first()
                conversation?.close()
                conversation = newConversation(e, savedMessages, profile.id)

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

    fun saveKbEntry(
        existingId: String?,
        topic: String,
        title: String,
        content: String,
        pinned: Boolean,
        extraData: Map<String, String> = emptyMap()
    ) {
        if (title.isBlank() || content.isBlank()) return
        val kbId = activeKbId
        scope.launch {
            try {
                val cleanTopic = topic.trim().ifBlank { "General" }
                val mergedExtra = extraData + ("titleSource" to "user")
                val saved = KbNotes.saveFromText(
                    dao = kbEntryDao,
                    kbId = kbId,
                    id = existingId,
                    kind = cleanTopic,
                    title = title.trim(),
                    content = content.trim(),
                    pinned = pinned,
                    topic = cleanTopic,
                    extraData = mergedExtra
                )
                if (kbId == GENERAL_KB_ID && cleanTopic.equals("User Projects", ignoreCase = true)) {
                    syncProjectNoteToPersonalProjects(saved.title, saved.content)
                }
                // Manual KB edits of table-owned fields sync to the tables at save time.
                val cid = currentCampaignId
                if (cid != null && kbId == campaignKbId(cid)) {
                    storyRepository.syncManualNoteToTables(cid, saved.id)
                }
            } catch (t: Throwable) {
                status = "Could not save note: ${t.message}"
            }
        }
    }

    fun renameKbEntry(id: String, newTitle: String, newTopic: String) {
        if (newTitle.isBlank()) return
        val kbId = activeKbId
        scope.launch {
            try {
                val existing = kbEntryDao.getById(id, kbId) ?: return@launch
                val oldTitle = existing.title
                val cleanTopic = newTopic.trim().ifBlank { existing.topic }
                val updated = KbNotes.renameEntry(
                    dao = kbEntryDao,
                    relationDao = relationDao,
                    kbId = kbId,
                    entry = existing,
                    newTitle = newTitle.trim(),
                    newTopic = cleanTopic,
                    titleSource = "user"
                )
                if (kbId == GENERAL_KB_ID && cleanTopic.equals("User Projects", ignoreCase = true)) {
                    renamePersonalProject(oldTitle, updated.title)
                }
            } catch (t: Throwable) {
                status = "Could not rename note: ${t.message}"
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
        scope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val targetFile = LlmEngineManager.resolveModelFileByName(context, name)
                    ?: throw java.io.FileNotFoundException("Model file '$name' not found.")
                withContext(Dispatchers.Main) {
                    status = "Loading model $name..."
                }
                reloadEngine(explicitFile = targetFile)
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

    suspend fun ensureEngine(ctxSize: Int = LlmEngineManager.DEFAULT_CONTEXT_WINDOW): Engine {
        val e = LlmEngineManager.ensureEngine(getApplication<Application>(), ctxSize)
        engine = e
        ready = true
        return e
    }

    fun unloadEngineForDream() {
        try {
            conversation?.close()
        } catch (e: Throwable) {
            android.util.Log.w("ChatViewModel", "Error closing conversation: ${e.message}")
        }
        conversation = null
        LlmEngineManager.unloadEngine()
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
        LlmEngineManager.unloadEngine()
        engine = null
        ready = false
        status = "Model unloaded"
    }

    fun closeAndExitApp(context: Context) {
        unloadEngine()
        (context as? android.app.Activity)?.finish()
    }

    suspend fun composeMusicFromPrompt(
        userPrompt: String,
        targetBpm: Int? = null,
        onChunk: (String) -> Unit = {}
    ): com.dmgallery.campfire.music.SongComposition = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        // 1) Ask the LLM ONLY for the settings spec. If anything fails,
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
                    maxOutputToken = 96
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

        // 2) The composer builds the actual 45-60s, 4-channel song and title brief.
        com.dmgallery.campfire.music.MusicTools.composeFromPromptWithTitle(userPrompt, spec, targetBpm)
    }

    private fun isLikelyVisionModel(modelPath: String): Boolean {
        val fileName = File(modelPath).name.lowercase()
        // Models known to have vision encoders (e.g. Gemma 4, PaliGemma, VL models)
        if (fileName.contains("gemma-4") || fileName.contains("gemma_4") ||
            fileName.contains("paligemma") || fileName.contains("vision") ||
            fileName.contains("-vl-") || fileName.endsWith("_vl.litertlm")) {
            if (!fileName.contains("bonsai") && !fileName.contains("qwen") && !fileName.contains("llama")) {
                return true
            }
        }
        return false
    }

    fun createEngineWithVisionFallback(modelPath: String, ctxSize: Int): Engine {
        val context = getApplication<Application>()
        val cachePath = context.cacheDir.path
        val preferVision = isLikelyVisionModel(modelPath)

        fun tryInitEngine(
            backend: Backend,
            visionBackend: Backend? = null,
            maxImages: Int = 0
        ): Engine? {
            var eng: Engine? = null
            return try {
                val config = if (visionBackend != null && maxImages > 0) {
                    EngineConfig(
                        modelPath = modelPath,
                        backend = backend,
                        maxNumTokens = ctxSize,
                        cacheDir = cachePath,
                        visionBackend = visionBackend,
                        maxNumImages = maxImages
                    )
                } else {
                    EngineConfig(
                        modelPath = modelPath,
                        backend = backend,
                        maxNumTokens = ctxSize,
                        cacheDir = cachePath
                    )
                }
                eng = Engine(config)
                eng.initialize()
                eng
            } catch (e: Throwable) {
                try { eng?.close() } catch (_: Throwable) {}
                android.util.Log.w(
                    "ChatViewModel",
                    "Engine init step failed (backend=$backend, visionBackend=$visionBackend): ${e.message}"
                )
                null
            }
        }

        val attempts: List<() -> Engine?> = if (preferVision) {
            listOf(
                { tryInitEngine(Backend.GPU(), Backend.GPU(), 1) },
                { tryInitEngine(Backend.CPU(), Backend.CPU(), 1) },
                { tryInitEngine(Backend.GPU()) },
                { tryInitEngine(Backend.CPU()) }
            )
        } else {
            // For text-only models (like Bonsai 8B, Qwen3, Llama, etc.), try text-only first to avoid tf_lite_vision_encoder missing error
            listOf(
                { tryInitEngine(Backend.GPU()) },
                { tryInitEngine(Backend.CPU()) },
                { tryInitEngine(Backend.GPU(), Backend.GPU(), 1) },
                { tryInitEngine(Backend.CPU(), Backend.CPU(), 1) }
            )
        }

        for (attempt in attempts) {
            val result = attempt()
            if (result != null) return result
        }

        throw IllegalStateException("Failed to initialize LiteRT-LM model with GPU or CPU (both text-only and vision modes failed). Ensure the model file is valid and compatible.")
    }

    suspend fun reloadEngine(
        ctxSize: Int = LlmEngineManager.DEFAULT_CONTEXT_WINDOW,
        explicitFile: File? = null
    ): Engine {
        val context = getApplication<Application>()
        if (explicitFile == null && LlmEngineManager.isAutoLoadSuppressed(context)) {
            ready = false
            val crashed = LlmEngineManager.getLastCrashedModelName(context)
            status = if (crashed != null) {
                "Model '$crashed' crashed on load and was unloaded. Select another model in Model Manager."
            } else {
                "Previous model crashed on load and was unloaded. Select another model in Model Manager."
            }
            throw IllegalStateException(status)
        }
        val targetFile = explicitFile ?: resolveModelFile()

        if (!targetFile.exists() || targetFile.length() == 0L) {
            status = "Model file '${targetFile.name}' not found or empty. Please download or import one in Model Manager."
            throw java.io.IOException("Model file not found: ${targetFile.name}")
        }

        conversation?.close()
        conversation = null

        try {
            val newEng = LlmEngineManager.loadModel(context, targetFile, ctxSize)
            engine = newEng
            activeLoadedModelName = targetFile.name
            crashedModelName = null
            status = "Ready"
            ready = true
            return newEng
        } catch (t: Throwable) {
            ready = false
            engine = null
            android.util.Log.e("ChatViewModel", "Engine initialization failed for model ${targetFile.name}", t)
            status = "Could not initialize model '${targetFile.name}': ${t.message ?: "Format error or incompatible model"}"
            throw t
        }
    }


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
                QnnDreamEngine.stopNativeProcess()
                try {
                    reloadEngine()
                    rebuildContext(chatId)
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
        return if (result.length > 1200) result.take(1200) + "â€¦" else result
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
        busy = true

        scope.launch {
            try {
                val chat = chatDao.getById(chatId) ?: return@launch
                if (chat.campaignId != null) {
                    repairStuckCampaign(chat.campaignId, chatId)
                }
                val savedMessages = messageDao.observeForChat(chatId).first()
                val openedMessages = savedMessages.map { saved ->
                    ChatMessage(
                        fromUser = saved.fromUser,
                        text = saved.text,
                        stats = saved.stats,
                        thinking = saved.thinking,
                        imagePath = saved.imagePath
                    )
                }

                // Populate the chat screen immediately from the database so the UI opens
                // right away without blocking on engine initialization or mutex contention.
                withContext(Dispatchers.Main.immediate) {
                    currentChatId = chat.id
                    currentSessionNotes = chat.sessionNotes
                    currentProfileId = chat.profileId ?: "general"
                    currentCampaignId = chat.campaignId
                    conversation?.close()
                    conversation = null
                    messages.clear()
                    messages.addAll(openedMessages)
                }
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
                    currentSessionNotes = ""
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

        // Sync Cost Estimator projects and Chess Profile into Council Knowledge Base
        scope.launch(Dispatchers.IO) {
            try {
                com.dmgallery.campfire.estimator.ProjectKbSync.syncAllProjects(getApplication(), database)
                ChessProfileSync.syncToKb(database)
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
                            kbEnabled = false,
                            smartSearchEnabled = true,
                            contactsEnabled = true,
                            phoneToolsEnabled = true,
                            imageGenEnabled = true,
                            musicGenEnabled = false,
                            sessionNotesEnabled = true
                        )
                    )
                } else {
                    var updatedGeneral = generalProfile
                    if (!generalProfile.toolsEnabled && !generalProfile.webSearchEnabled && !generalProfile.kiwixEnabled) {
                        updatedGeneral = updatedGeneral.copy(
                            toolsEnabled = true,
                            webSearchEnabled = true,
                            kiwixEnabled = true,
                            kiwixCategories = if (generalProfile.kiwixCategories.isBlank()) "General" else generalProfile.kiwixCategories
                        )
                    }
                    if (updatedGeneral.temperature > 0.85f) {
                        updatedGeneral = updatedGeneral.copy(temperature = 0.7f)
                    }
                    val isBuiltInPrompt = updatedGeneral.systemPrompt.startsWith("You are Campfire") ||
                            updatedGeneral.systemPrompt.startsWith("You are the Council")
                    if (isBuiltInPrompt && updatedGeneral.systemPrompt != SYSTEM_PROMPT) {
                        updatedGeneral = updatedGeneral.copy(systemPrompt = SYSTEM_PROMPT)
                    }
                    if (updatedGeneral != generalProfile) {
                        profileDao.save(updatedGeneral)
                    }
                }
                val nowMs = System.currentTimeMillis()
                val existingDm = profileDao.getById(DM_PROFILE_ID)
                if (existingDm == null) {
                    profileDao.save(
                        ProfileEntity(
                            id = DM_PROFILE_ID,
                            name = "Dungeon Master",
                            systemPrompt = DndConfig.DM_PROMPT,
                            createdAt = nowMs,
                            thinkingEnabled = false,
                            mtpEnabled = true,
                            temperature = 1.0f,
                            topK = 40,
                            topP = 0.95f,
                            maxTokens = 1536,
                            contextWindowSize = 8192,
                            kiwixEnabled = false,
                            kiwixCategories = ""
                        )
                    )
                } else if (existingDm.temperature < 0.95f) {
                    profileDao.save(existingDm.copy(temperature = 1.0f))
                }
                val existingHelper = profileDao.getById(HELPER_PROFILE_ID)
                if (existingHelper == null) {
                    profileDao.save(
                        ProfileEntity(
                            id = HELPER_PROFILE_ID,
                            name = "DM Helper",
                            systemPrompt = DndConfig.HELPER_PROMPT,
                            createdAt = nowMs,
                            thinkingEnabled = false,
                            mtpEnabled = true,
                            temperature = 1.0f,
                            topK = 40,
                            topP = 0.95f,
                            maxTokens = 1536,
                            contextWindowSize = 8192,
                            kiwixEnabled = false,
                            kiwixCategories = ""
                        )
                    )
                } else if (existingHelper.temperature < 0.95f) {
                    profileDao.save(existingHelper.copy(temperature = 1.0f))
                }
            } catch (t: Throwable) {
                status = "Profile database error: ${t.message}"
                initialLoadDone = true
                return@launch
            }
            try {
                chatDao.deleteEmptyChats()
            } catch (t: Throwable) {
                status = "Database error: ${t.message}"
                initialLoadDone = true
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
                    // The chat's own profile is authoritative. Falling back to the globally
                    // remembered profile would reopen a plain assistant chat with the DM
                    // profile, which shows the D&D action dock and hides the composer.
                    val targetProfileId = recentChat.profileId?.ifBlank { null }
                        ?: savedProfileId?.ifBlank { null }
                        ?: "general"
                    currentProfileId = targetProfileId
                } else {
                    // No empty chat rows: a chat is persisted only once it has a message.
                    currentProfileId = savedProfileId?.ifBlank { null } ?: "general"
                }

                val app = getApplication<Application>()
                if (LlmEngineManager.isAutoLoadSuppressed(app)) {
                    val crashed = LlmEngineManager.getLastCrashedModelName(app)
                    crashedModelName = crashed
                    activeLoadedModelName = ""
                    ready = false
                    status = if (crashed != null) {
                        "Model '$crashed' crashed on load and was unloaded. Select another model."
                    } else {
                        "Previous model crashed on load and was unloaded. Select another model."
                    }
                } else {
                    val targetFile = resolveModelFile()
                    activeLoadedModelName = targetFile.name

                    val activeProf = profiles.firstOrNull { it.id == currentProfileId } ?: profileDao.getById(currentProfileId)
                    val ctxSize = activeProf?.contextWindowSize ?: 8192
                    engineCtx = ctxSize

                    if (targetFile.exists() && targetFile.length() > 0) {
                        LlmEngineManager.beginModelLoadGuard(app, targetFile.name)
                        try {
                            val e = ensureEngine()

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
                        } finally {
                            LlmEngineManager.endModelLoadGuard(app)
                        }
                    } else {
                        status = "Model file not found. Please download one in Model Manager."
                    }
                }
            } catch (t: Throwable) {
                status = "ERROR: ${t::class.simpleName}: ${t.message}"
            } finally {
                initialLoadDone = true
            }
        }
    }

    override fun onCleared() {
        voiceEngine.release()
        scope.cancel()
        conversation?.close()
        // Shared engine managed by LlmEngineManager remains hot for side button assistant
    }
}

class MainActivity : ComponentActivity() {
    private val vm: ChatViewModel by viewModels()
    private val chessVm: ChessViewModel by viewModels()
    private val estimatorVm: com.dmgallery.campfire.estimator.EstimatorViewModel by viewModels()
    private val receiptVm: com.dmgallery.campfire.estimator.receipts.ReceiptViewModel by viewModels()
    private val codingVm: com.dmgallery.campfire.coding.CodingViewModel by viewModels()

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNudgeIntent(intent)
    }

    private fun handleNudgeIntent(intent: android.content.Intent?) {
        val (sourceKey, typeKey) = com.dmgallery.campfire.nudge.NudgeNavigator.handleIntent(intent)
        if (!sourceKey.isNullOrBlank()) {
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val db = DatabaseProvider.get(applicationContext)
                    val cur = db.nudgeStateDao().get(sourceKey)
                    if (cur != null) {
                        db.nudgeStateDao().upsert(cur.copy(ignoredCount = 0))
                    }
                    db.nudgeLogDao().insert(
                        com.dmgallery.campfire.nudge.NudgeLogEntity(
                            type = typeKey ?: "",
                            key = sourceKey,
                            at = System.currentTimeMillis(),
                            outcome = "tapped",
                            countsTowardCap = false
                        )
                    )
                } catch (_: Throwable) {
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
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
        handleNudgeIntent(intent)
        lifecycleScope.launch(Dispatchers.IO) {
            if (!LlmEngineManager.isAutoLoadSuppressed(applicationContext)) {
                try {
                    LlmEngineManager.ensureEngine(applicationContext)
                } catch (_: Throwable) {
                }
            }
            try {
                com.dmgallery.campfire.nudge.NudgeScheduler.reconcileAll(applicationContext)
            } catch (_: Throwable) {
            }
        }
        setContent {
            CampfireTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    when {
                        !vm.initialLoadDone && vm.startupModelFound -> SummoningCouncilScreen(
                            councilName = vm.councilName,
                            status = vm.status
                        )
                        !vm.initialLoadDone -> Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                        )
                        vm.ready && vm.ownerName.isBlank() -> CouncilNameEntryScreen(
                            onSubmit = { vm.updateOwnerName(it) }
                        )
                        else -> CampfireApp(
                            vm = vm,
                            chessVm = chessVm,
                            estimatorVm = estimatorVm,
                            receiptVm = receiptVm,
                            codingVm = codingVm,
                            initialScreen = if (vm.ready) AppScreen.HOME else AppScreen.MODEL_MANAGER
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CampfireSideDrawerSheet(
    vm: ChatViewModel,
    currentScreen: AppScreen,
    onNavigateToScreen: (AppScreen) -> Unit,
    onCloseDrawer: () -> Unit
) {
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
                    vm.councilName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            onNavigateToScreen(AppScreen.HOME)
                            onCloseDrawer()
                        }
                )
                IconButton(
                    onClick = {
                        if (vm.ready && !vm.busy) {
                            vm.newChat()
                            onNavigateToScreen(AppScreen.CHAT)
                            onCloseDrawer()
                        }
                    }
                ) {
                    Icon(Icons.Default.Add, contentDescription = "New Chat")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

            // Section 1: Recent Chats on top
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
                            icon = {
                                Icon(
                                    Icons.Default.Chat,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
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
                                onNavigateToScreen(AppScreen.CHAT)
                                onCloseDrawer()
                            },
                            badge = {
                                IconButton(
                                    onClick = { vm.deleteChat(chat.id) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Delete chat",
                                        tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            },
                            shape = RoundedCornerShape(0.dp)
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            }

            // Options under recent chats without emojis
            NavigationDrawerItem(
                icon = {
                    Icon(Icons.Default.Storage, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                label = { Text("Model Manager") },
                selected = currentScreen == AppScreen.MODEL_MANAGER,
                onClick = {
                    onNavigateToScreen(AppScreen.MODEL_MANAGER)
                    onCloseDrawer()
                },
                shape = RoundedCornerShape(0.dp)
            )

            NavigationDrawerItem(
                icon = {
                    Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                label = { Text("Manage AI Personas") },
                selected = currentScreen == AppScreen.CREATE_PROFILE,
                onClick = {
                    onNavigateToScreen(AppScreen.CREATE_PROFILE)
                    onCloseDrawer()
                },
                shape = RoundedCornerShape(0.dp)
            )

            NavigationDrawerItem(
                icon = {
                    Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                label = { Text("Nudges & Brief") },
                selected = currentScreen == AppScreen.NUDGES,
                onClick = {
                    onNavigateToScreen(AppScreen.NUDGES)
                    onCloseDrawer()
                },
                shape = RoundedCornerShape(0.dp)
            )

            NavigationDrawerItem(
                icon = {
                    Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                label = { Text("Open-Source Credits") },
                selected = currentScreen == AppScreen.CREDITS,
                onClick = {
                    onNavigateToScreen(AppScreen.CREDITS)
                    onCloseDrawer()
                },
                shape = RoundedCornerShape(0.dp)
            )
        }
    }
}

@Composable
fun CampfireApp(
    vm: ChatViewModel,
    chessVm: ChessViewModel,
    estimatorVm: com.dmgallery.campfire.estimator.EstimatorViewModel,
    receiptVm: com.dmgallery.campfire.estimator.receipts.ReceiptViewModel,
    codingVm: com.dmgallery.campfire.coding.CodingViewModel,
    initialScreen: AppScreen = AppScreen.HOME
) {
    var currentScreen by rememberSaveable { mutableStateOf(initialScreen) }
    var highlightProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var kiwixReaderUrl by rememberSaveable { mutableStateOf("https://campfire.zim/main") }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current

    val pendingDest = com.dmgallery.campfire.nudge.NudgeNavigator.pending
    LaunchedEffect(pendingDest) {
        val dest = com.dmgallery.campfire.nudge.NudgeNavigator.consume() ?: return@LaunchedEffect
        when (dest) {
            is com.dmgallery.campfire.nudge.NudgeDestination.Chess -> currentScreen = AppScreen.CHESS
            is com.dmgallery.campfire.nudge.NudgeDestination.DndCampaign -> {
                val exists = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    DatabaseProvider.get(appContext).campaignDao().getById(dest.campaignId) != null
                }
                if (exists) {
                    vm.selectCampaign(dest.campaignId)
                    currentScreen = AppScreen.DND_CAMPAIGN
                } else {
                    currentScreen = AppScreen.HOME
                }
            }
            is com.dmgallery.campfire.nudge.NudgeDestination.Project -> {
                highlightProjectId = dest.projectId
                currentScreen = AppScreen.PERSONAL_PROJECTS
            }
            is com.dmgallery.campfire.nudge.NudgeDestination.Todos -> currentScreen = AppScreen.TODO_LIST
            is com.dmgallery.campfire.nudge.NudgeDestination.Brief -> currentScreen = AppScreen.HOME
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = currentScreen != AppScreen.KIWIX_READER && !(currentScreen == AppScreen.CHAT && vm.currentCampaignId != null),
        drawerContent = {
            CampfireSideDrawerSheet(
                vm = vm,
                currentScreen = currentScreen,
                onNavigateToScreen = { screen ->
                    if (screen == AppScreen.LOCAL_DREAM) {
                        vm.unloadEngineForDream()
                    }
                    currentScreen = screen
                },
                onCloseDrawer = { scope.launch { drawerState.close() } }
            )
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
            AppScreen.CHAT -> {
                if (vm.currentCampaignId != null && vm.combatState.active && vm.sheet != null) {
                    com.dmgallery.campfire.dnd.ui.CombatScreen(
                        vm = vm,
                        onReturnToChat = { }
                    )
                } else {
                    ActiveChatScreen(
                        vm = vm,
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onNavigateToModelManager = { currentScreen = AppScreen.MODEL_MANAGER },
                        onNavigateToCreateProfile = { currentScreen = AppScreen.CREATE_PROFILE },
                        onBackToCampaign = { currentScreen = AppScreen.DND_CAMPAIGN }
                    )
                }
            }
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
                onNavigateToReader = { targetUrl ->
                    kiwixReaderUrl = targetUrl ?: "https://campfire.zim/main"
                    currentScreen = AppScreen.KIWIX_READER
                }
            )
            AppScreen.KIWIX_READER -> KiwixReaderScreen(
                vm = vm,
                initialUrl = kiwixReaderUrl,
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
                    Runtime.getRuntime().gc()
                },
                onReloadLlm = {
                    scope.launch(Dispatchers.IO) {
                        try {
                            kotlinx.coroutines.delay(500)
                            System.gc()
                            Runtime.getRuntime().gc()
                            android.util.Log.i("MainActivity", "Navigated away from LocalDream: Reloading LLM engine...")
                            vm.reloadEngine()
                            android.util.Log.i("MainActivity", "LLM engine reloaded and ready.")
                        } catch (e: Exception) {
                            android.util.Log.w("MainActivity", "Error reloading LLM engine after LocalDream: ${e.message}")
                        }
                    }
                }
            )
            AppScreen.VIEW_IMAGES -> ViewImagesScreen(
                onNavigateHome = { currentScreen = AppScreen.HOME },
                onNavigateToDream = {
                    vm.unloadEngineForDream()
                    currentScreen = AppScreen.LOCAL_DREAM
                }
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
                },
                onOpenSession0 = { id ->
                    vm.openSession0Draft(id)
                    currentScreen = AppScreen.DND_SESSION0
                }
            )
            AppScreen.DND_BUILDER -> DndBuilderScreen(
                vm = vm,
                onBack = { currentScreen = AppScreen.DND_LIST },
                onStarted = { currentScreen = AppScreen.DND_BUILDING },
                onStartSession0 = { currentScreen = AppScreen.DND_SESSION0 }
            )
            AppScreen.DND_SESSION0 -> DndSession0Screen(
                vm = vm,
                onBack = { currentScreen = AppScreen.DND_LIST },
                onBuildStarted = { currentScreen = AppScreen.DND_BUILDING }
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
            AppScreen.NUDGES -> com.dmgallery.campfire.nudge.ui.NudgeSettingsScreen(
                onNavigateHome = { currentScreen = AppScreen.HOME },
                onOpenProjects = {
                    highlightProjectId = null
                    currentScreen = AppScreen.PERSONAL_PROJECTS
                },
                onOpenTodos = { currentScreen = AppScreen.TODO_LIST }
            )
            AppScreen.PERSONAL_PROJECTS -> com.dmgallery.campfire.nudge.ui.PersonalProjectsScreen(
                highlightProjectId = highlightProjectId,
                onBack = {
                    highlightProjectId = null
                    currentScreen = AppScreen.NUDGES
                }
            )
            AppScreen.TODO_LIST -> com.dmgallery.campfire.nudge.ui.TodoScreen(
                onBack = { currentScreen = AppScreen.NUDGES }
            )
            AppScreen.CODING_HOME -> com.dmgallery.campfire.coding.ui.CodingHomeScreen(
                vm = codingVm,
                onBack = { currentScreen = AppScreen.HOME }
            )

            // â”€â”€ ESTIMATOR_HOME â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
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

            // â”€â”€ ESTIMATE_NEW â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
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
                                val session = if (vm.ready) CampfireLlmSession { vm.ensureEngine() } else null
                                estimatorVm.approveScopeAndCalculateCost(approved, session = session)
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
                            errorBanner = specError,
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

            // â”€â”€ ESTIMATE_REVIEW â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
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
                        initialClientName = project?.clientName ?: "",
                        initialClientAddress = project?.address ?: "",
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
                        onExportPdf  = { phone ->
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
                                scopeItems = emptyList(),
                                clientPhone = phone
                            )
                            com.dmgallery.campfire.estimator.pdf.PdfShareHelper.shareOrView(context, file, "Estimate - ${proj.name}")
                        },
                        onApproveQuote = { cName, cPhone, cAddr ->
                            estimatorVm.approveQuoteAndFileProject(
                                estimateId = result.estimateId,
                                projectId = result.projectId,
                                clientName = cName,
                                clientAddress = cAddr
                            )
                            estimatorVm.selectProject(result.projectId)
                            currentScreen = AppScreen.PROJECT_DETAIL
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

            // â”€â”€ RECEIPT_CAPTURE â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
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

            // â”€â”€ RECEIPT_REVIEW â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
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

            // â”€â”€ RECEIPT_LIST â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
            AppScreen.RECEIPT_LIST -> {
                ReceiptListScreen(
                    vm = receiptVm,
                    onBack = { currentScreen = AppScreen.ESTIMATOR_HOME },
                    onNewReceipt = { currentScreen = AppScreen.RECEIPT_CAPTURE }
                )
            }

            // â”€â”€ PROJECT_LIST â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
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

            // â”€â”€ YEAR_ARCHIVE â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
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

            // â”€â”€ PROJECT_DETAIL â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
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
                        GenerationProgressScreen(GenerationProgress("Loading projectâ€¦"))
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
            CampfireSideDrawerSheet(
                vm = vm,
                currentScreen = AppScreen.HOME,
                onNavigateToScreen = onNavigateToScreen,
                onCloseDrawer = { scope.launch { drawerState.close() } }
            )
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        var showRename by remember { mutableStateOf(false) }
                        Text(
                            vm.councilName,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { showRename = true }
                        )
                        if (showRename) {
                            CouncilRenameDialog(
                                currentName = vm.ownerName,
                                onDismiss = { showRename = false },
                                onSave = { newName ->
                                    vm.updateOwnerName(newName)
                                    showRename = false
                                }
                            )
                        }
                    },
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
                                    if (!vm.ready && vm.crashedModelName == null) {
                                        TextButton(onClick = {
                                            showStatusDialog = false
                                            scope.launch {
                                                try {
                                                    vm.reloadEngine()
                                                } catch (_: Throwable) {
                                                }
                                            }
                                        }) { Text("Retry Load") }
                                    } else {
                                        TextButton(onClick = { showStatusDialog = false }) { Text("OK") }
                                    }
                                },
                                dismissButton = {
                                    if (!vm.ready && vm.crashedModelName == null) {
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                com.dmgallery.campfire.nudge.ui.BriefHomeCard()
                // Top button across entire top
                HomeBigButton(
                    text = "New Chat",
                    onClick = {
                        if (vm.ready && !vm.busy) {
                            vm.newChat()
                            onNavigateToScreen(AppScreen.CHAT)
                        }
                    }
                )

                // 2 columns: Row 1 - Image Gen & 16-Bit Music Studio
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HomeTileButton(
                        text = "Image Gen",
                        onClick = {
                            vm.unloadEngineForDream()
                            onNavigateToScreen(AppScreen.LOCAL_DREAM)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    HomeTileButton(
                        text = "16-Bit Music Studio",
                        onClick = {
                            onNavigateToScreen(AppScreen.MUSIC_STUDIO)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                // 2 columns: Row 2 - Chess & Cost Estimator
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HomeTileButton(
                        text = "Chess",
                        onClick = {
                            onNavigateToScreen(AppScreen.CHESS)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    HomeTileButton(
                        text = "Cost Estimator",
                        onClick = {
                            onNavigateToScreen(AppScreen.ESTIMATOR_HOME)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                // 2 columns: Row 3 - Coding Agent & D&D Campaign
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HomeTileButton(
                        text = "Coding Agent",
                        onClick = {
                            onNavigateToScreen(AppScreen.CODING_HOME)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    HomeTileButton(
                        text = "D&D Campaign",
                        onClick = {
                            onNavigateToScreen(AppScreen.DND_LIST)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Single column row: Knowledge Bases
                HomeBigButton(
                    text = "Knowledge Bases",
                    onClick = {
                        onNavigateToScreen(AppScreen.KB_HUB)
                    }
                )

                Spacer(Modifier.height(4.dp))

                val homeContext = LocalContext.current
                OutlinedButton(
                    onClick = {
                        vm.closeAndExitApp(homeContext)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Close App & Unload Model", fontWeight = FontWeight.Bold)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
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
                gridItems(images) { file ->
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
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(0.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    ) {
        Box(
            modifier = Modifier
                .padding(vertical = 20.dp, horizontal = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 2.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun HomeTileButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(96.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(0.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    ) {
        Box(
            modifier = Modifier
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                letterSpacing = 1.sp,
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

            vm.crashedModelName?.let { crashedName ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Model Unloaded After Crash",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = "Loading '$crashedName' crashed the app (likely too large for this device's memory). It has been unloaded so you can select another model below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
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
                                Text("$sizeText â€¢ ${spec?.fileName ?: ""}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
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
                                Text("$sizeMb â€¢ ${file.absolutePath}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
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
                                Text("$sizeMb â€¢ ${file.absolutePath}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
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
                .imePadding()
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

                        // TOOL CAPABILITIES
                        Text(
                            "Tool Capabilities",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )

                        // 1. Web Access
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Web Access", fontWeight = FontWeight.Medium)
                                Text("Allows AI to search and fetch content from the live web", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = vm.profileWebSearchEnabledDraft,
                                onCheckedChange = { vm.setProfileWebSearchEnabled(it) }
                            )
                        }

                        // 2. Smart Search
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Smart Search", fontWeight = FontWeight.Medium)
                                Text("Intelligent search hierarchy across web and offline Kiwix", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = vm.profileKiwixEnabledDraft,
                                onCheckedChange = { vm.setProfileKiwixEnabled(it) }
                            )
                        }

                        // 2b. Session Facts
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Session Facts", fontWeight = FontWeight.Medium)
                                Text("Auto-remember concrete user facts and overrides per chat", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = vm.profileSessionNotesEnabledDraft,
                                onCheckedChange = { vm.setProfileSessionNotesEnabled(it) }
                            )
                        }

                        // 3. Contacts
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Contacts & Messaging", fontWeight = FontWeight.Medium)
                                Text("Access contacts, send SMS messages and compose emails", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = vm.profileContactsDraft,
                                onCheckedChange = { vm.setProfileContacts(it) }
                            )
                        }

                        // 4. Phone Tools
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Phone Tools", fontWeight = FontWeight.Medium)
                                Text("Calendar events, alarms, timers, and reminders", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = vm.profilePhoneToolsDraft,
                                onCheckedChange = { vm.setProfilePhoneTools(it) }
                            )
                        }

                        // 5. Image Generation
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Image Generation", fontWeight = FontWeight.Medium)
                                Text("Generate images directly using on-device image models", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = vm.profileImageGenDraft,
                                onCheckedChange = { vm.setProfileImageGen(it) }
                            )
                        }

                        // 6. Music Generation
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Music Generation", fontWeight = FontWeight.Medium)
                                Text("Generate musical clips and songs using on-device audio models", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = vm.profileMusicGenDraft,
                                onCheckedChange = { vm.setProfileMusicGen(it) }
                            )
                        }

                        HorizontalDivider()

                        // ADVANCED GENERATION PARAMETERS DROPDOWN
                        var advancedParamsExpanded by remember { mutableStateOf(false) }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { advancedParamsExpanded = !advancedParamsExpanded },
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "Advanced Generation Parameters",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Icon(
                                    imageVector = if (advancedParamsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = if (advancedParamsExpanded) "Collapse" else "Expand"
                                )
                            }
                        }

                        AnimatedVisibility(visible = advancedParamsExpanded) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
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

                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Enable Speculative Decoding (MTP)", fontWeight = FontWeight.Medium)
                                        Text("Accelerates token generation via multi-token prediction", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Switch(
                                        checked = vm.profileMtpDraft,
                                        onCheckedChange = { vm.setProfileMtp(it) }
                                    )
                                }
                            }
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

            // DM personas belong to the D&D campaign flow, not the persona list.
            vm.profiles
                .filterNot { it.id == DM_PROFILE_ID || it.id == HELPER_PROFILE_ID }
                .forEach { profile ->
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
    var showDiceRollDialog by rememberSaveable { mutableStateOf(false) }
    var pendingRollRequest by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingRollDifficulty by rememberSaveable { mutableStateOf<Difficulty>(Difficulty.MEDIUM) }
    var pendingRollActionContext by rememberSaveable { mutableStateOf<String>("") }
    var pendingAttack by remember { mutableStateOf<Attack?>(null) }
    var showTargetSelectionDialog by remember { mutableStateOf(false) }
    var editingChatKbEntry by remember { mutableStateOf<KbEntryEntity?>(null) }
    var editingChatKbExtraData by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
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

    val pickDocument = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.setPendingAttachment(uri)
        }
    }

    var cameraPhotoUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val takePhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        if (success && cameraPhotoUri != null) {
            vm.setPendingAttachment(cameraPhotoUri!!)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            try {
                val attachDir = File(ctx.filesDir, "chat_attachments").apply { if (!exists()) mkdirs() }
                val photoFile = File(attachDir, "cam_${System.currentTimeMillis()}.jpg").apply { createNewFile() }
                val uri = androidx.core.content.FileProvider.getUriForFile(
                    ctx,
                    "${ctx.packageName}.fileprovider",
                    photoFile
                )
                cameraPhotoUri = uri
                takePhotoLauncher.launch(uri)
            } catch (e: Exception) {
                vm.status = "Camera launch error: ${e.message}"
            }
        } else {
            android.widget.Toast.makeText(ctx, "Camera permission is required to take photos", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    var showAttachmentDialog by remember { mutableStateOf(false) }

    fun launchCamera() {
        val hasPermission = androidx.core.content.ContextCompat.checkSelfPermission(
            ctx,
            android.Manifest.permission.CAMERA
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        if (hasPermission) {
            try {
                val attachDir = File(ctx.filesDir, "chat_attachments").apply { if (!exists()) mkdirs() }
                val photoFile = File(attachDir, "cam_${System.currentTimeMillis()}.jpg").apply { createNewFile() }
                val uri = androidx.core.content.FileProvider.getUriForFile(
                    ctx,
                    "${ctx.packageName}.fileprovider",
                    photoFile
                )
                cameraPhotoUri = uri
                takePhotoLauncher.launch(uri)
            } catch (e: Exception) {
                vm.status = "Camera launch error: ${e.message}"
                android.widget.Toast.makeText(ctx, "Could not open camera: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
            }
        } else {
            cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA)
        }
    }

    // Dialog state for active parameters including prompt and voice
    val effectiveProfile = vm.activeChatProfileOverride ?: selectedProfile
    var activePrompt by remember(selectedProfile?.id, vm.activeChatPromptOverride) {
        mutableStateOf(vm.activeChatPromptOverride ?: effectiveProfile?.systemPrompt ?: "")
    }
    var activeVoice by remember(selectedProfile?.id, vm.activeChatVoiceOverride) {
        mutableStateOf(vm.activeChatVoiceOverride ?: vm.getVoiceForProfile(selectedProfile?.id))
    }
    var activeVoiceSpeed by remember(selectedProfile?.id, vm.activeChatVoiceSpeedOverride) {
        mutableStateOf(vm.activeChatVoiceSpeedOverride ?: vm.getSpeedForProfile(selectedProfile?.id))
    }
    var activeAutoSpeak by remember(selectedProfile?.id, vm.activeChatAutoSpeakOverride) {
        mutableStateOf(vm.activeChatAutoSpeakOverride ?: vm.getAutoSpeakForProfile(selectedProfile?.id))
    }
    var voiceDropdownOpen by remember { mutableStateOf(false) }
    var advancedSettingsExpanded by remember { mutableStateOf(false) }

    var activeCtx by remember(selectedProfile?.id) { mutableStateOf(effectiveProfile?.contextWindowSize ?: 4096) }
    var activeTemp by remember(selectedProfile?.id) { mutableStateOf(effectiveProfile?.temperature ?: 0.7f) }
    var activeTopK by remember(selectedProfile?.id) { mutableStateOf(effectiveProfile?.topK ?: 40) }
    var activeTopP by remember(selectedProfile?.id) { mutableStateOf(effectiveProfile?.topP ?: 0.95f) }
    var activeMaxTokens by remember(selectedProfile?.id) { mutableStateOf(effectiveProfile?.maxTokens ?: 1024) }
    var activeMtp by remember(selectedProfile?.id) { mutableStateOf(effectiveProfile?.mtpEnabled ?: true) }
    var activeWebSearch by remember(selectedProfile?.id) { mutableStateOf(effectiveProfile?.webSearchEnabled ?: false) }
    var activeSmartSearch by remember(selectedProfile?.id) { mutableStateOf(effectiveProfile?.smartSearchEnabled ?: effectiveProfile?.kiwixEnabled ?: false) }
    var activeContacts by remember(selectedProfile?.id) { mutableStateOf(effectiveProfile?.contactsEnabled ?: false) }
    var activePhoneTools by remember(selectedProfile?.id) { mutableStateOf(effectiveProfile?.phoneToolsEnabled ?: false) }
    var activeImageGen by remember(selectedProfile?.id) { mutableStateOf(effectiveProfile?.imageGenEnabled ?: false) }
    var activeMusicGen by remember(selectedProfile?.id) { mutableStateOf(effectiveProfile?.musicGenEnabled ?: false) }
    var showSheet by remember { mutableStateOf(false) }
    var showJournalModal by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    var thinkingBadgeText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(thinkingBadgeText) {
        if (thinkingBadgeText != null) {
            delay(1600)
            thinkingBadgeText = null
        }
    }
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
            title = { Text("Active Chat Settings") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Persona info
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text("Loaded AI Persona", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text(
                                    selectedProfile?.name ?: "General Assistant",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    // Direct prompt editor
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Persona System Prompt (Active Chat)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = activePrompt,
                            onValueChange = { activePrompt = it },
                            placeholder = { Text("Enter system prompt instructions for this chat...") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            maxLines = 7
                        )
                        Text(
                            "Changes to this prompt only apply to this active chat session and won't overwrite your saved persona.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    HorizontalDivider()

                    // Voice options
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Voice Options (Text-to-Speech)",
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
                                        vm.voiceEngine.getVoiceLabel(activeVoice),
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                    Icon(Icons.Default.ExpandMore, contentDescription = null)
                                }
                                DropdownMenu(
                                    expanded = voiceDropdownOpen,
                                    onDismissRequest = { voiceDropdownOpen = false }
                                ) {
                                    vm.voiceEngine.getAvailableVoices().forEach { (vId, vLabel) ->
                                        DropdownMenuItem(
                                            text = { Text(vLabel) },
                                            onClick = {
                                                activeVoice = vId
                                                voiceDropdownOpen = false
                                                if (vId != "disabled") {
                                                    vm.voiceEngine.speak("This is a preview of ${vLabel.take(20)}", vId, activeVoiceSpeed)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                            if (activeVoice != "disabled") {
                                IconButton(onClick = {
                                    vm.voiceEngine.speak("Greetings! This is a voice preview.", activeVoice, activeVoiceSpeed)
                                }) {
                                    Icon(
                                        imageVector = Icons.Default.VolumeUp,
                                        contentDescription = "Preview voice",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (vm.voiceEngine.isSpeaking) {
                                    IconButton(onClick = { vm.stopSpeaking() }) {
                                        Icon(
                                            imageVector = Icons.Default.VolumeOff,
                                            contentDescription = "Stop voice",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Voice Speed", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                String.format(Locale.getDefault(), "%.2fx", activeVoiceSpeed),
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Slider(
                            value = activeVoiceSpeed,
                            onValueChange = { activeVoiceSpeed = it },
                            valueRange = 0.6f..1.4f,
                            steps = 15,
                            enabled = activeVoice != "disabled"
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Auto-speak Responses",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Switch(
                                checked = activeAutoSpeak,
                                onCheckedChange = { activeAutoSpeak = it },
                                enabled = activeVoice != "disabled"
                            )
                        }
                    }

                    HorizontalDivider()

                    // Tool Capabilities
                    Text(
                        "Tool Capabilities",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )

                    // 1. Web Access
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Web Access", style = MaterialTheme.typography.bodyMedium)
                            Text("Live web search and browsing access", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = activeWebSearch,
                            onCheckedChange = { activeWebSearch = it }
                        )
                    }

                    // 2. Smart Search
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Smart Search", style = MaterialTheme.typography.bodyMedium)
                            Text("Hierarchical search across web and offline Kiwix", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = activeSmartSearch,
                            onCheckedChange = { activeSmartSearch = it }
                        )
                    }

                    // 3. Contacts
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Contacts & Messaging", style = MaterialTheme.typography.bodyMedium)
                            Text("Phone contacts, SMS messaging and emails", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = activeContacts,
                            onCheckedChange = { activeContacts = it }
                        )
                    }

                    // 4. Phone Tools
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Phone Tools", style = MaterialTheme.typography.bodyMedium)
                            Text("Calendar, alarms, timers, and reminders", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = activePhoneTools,
                            onCheckedChange = { activePhoneTools = it }
                        )
                    }

                    // 5. Image Generation
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Image Generation", style = MaterialTheme.typography.bodyMedium)
                            Text("On-device AI image generation", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = activeImageGen,
                            onCheckedChange = { activeImageGen = it }
                        )
                    }

                    // 6. Music Generation
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Music Generation", style = MaterialTheme.typography.bodyMedium)
                            Text("On-device AI music generation", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = activeMusicGen,
                            onCheckedChange = { activeMusicGen = it }
                        )
                    }

                    HorizontalDivider()

                    // Advanced Settings Expandable Dropdown
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { advancedSettingsExpanded = !advancedSettingsExpanded },
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "Advanced Settings",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Icon(
                                imageVector = if (advancedSettingsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (advancedSettingsExpanded) "Collapse" else "Expand"
                            )
                        }
                    }

                    AnimatedVisibility(visible = advancedSettingsExpanded) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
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

                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Enable MTP Decoding", style = MaterialTheme.typography.bodyMedium)
                                    Text("Speculative decoding for faster generation", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(
                                    checked = activeMtp,
                                    onCheckedChange = { activeMtp = it }
                                )
                            }

                            if (vm.currentCampaignId != null) {
                                HorizontalDivider()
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
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSettingsDialog = false
                        vm.updateActiveChatSessionSettings(
                            customPrompt = activePrompt,
                            temperature = activeTemp,
                            topK = activeTopK,
                            topP = activeTopP,
                            maxTokens = activeMaxTokens,
                            contextWindowSize = activeCtx,
                            thinkingEnabled = vm.thinkingOn,
                            mtpEnabled = activeMtp,
                            toolsEnabled = true,
                            webSearchEnabled = activeWebSearch,
                            kiwixEnabled = activeSmartSearch,
                            kiwixCategories = "General",
                            kbEnabled = true,
                            voice = activeVoice,
                            voiceSpeed = activeVoiceSpeed,
                            autoSpeak = activeAutoSpeak,
                            contactsEnabled = activeContacts,
                            phoneToolsEnabled = activePhoneTools,
                            imageGenEnabled = activeImageGen,
                            musicGenEnabled = activeMusicGen
                        )
                    }
                ) {
                    Text("Apply to Active Chat")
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
    // Only a campaign chat is a D&D chat. A plain assistant chat that happens to use the
    // DM profile must keep its normal composer and message layout.
    val isDndMode = (vm.currentCampaignId != null)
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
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
                                    // DM personas are not user-selectable; they only drive campaigns.
                                    vm.profiles
                                        .filterNot { it.id == DM_PROFILE_ID || it.id == HELPER_PROFILE_ID }
                                        .forEach { profile ->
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

                            IconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val willBeOn = !vm.thinkingOn
                                    thinkingBadgeText = if (willBeOn) "Thinking ON" else "Thinking OFF"
                                    vm.toggleThinking()
                                },
                                modifier = Modifier
                                    .padding(start = 4.dp)
                                    .size(36.dp)
                                    .border(
                                        if (!vm.thinkingOn) BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                                        else BorderStroke(0.dp, androidx.compose.ui.graphics.Color.Transparent),
                                        CircleShape
                                    )
                                    .background(
                                        if (vm.thinkingOn) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                                        shape = CircleShape
                                    )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Psychology,
                                    contentDescription = if (vm.thinkingOn) "Thinking enabled (tap to disable)" else "Thinking disabled (tap to enable)",
                                    tint = if (vm.thinkingOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            AnimatedVisibility(
                                visible = thinkingBadgeText != null,
                                enter = fadeIn(),
                                exit = fadeOut()
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                                    modifier = Modifier.padding(start = 4.dp)
                                ) {
                                    Text(
                                        text = thinkingBadgeText.orEmpty(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            if (selectedProfile?.sessionNotesEnabled != false) {
                                val factCount = remember(vm.currentSessionNotes) {
                                    SessionFactsScribe.countFacts(vm.currentSessionNotes)
                                }
                                Surface(
                                    onClick = { vm.showSessionFactsDialog = true },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (factCount > 0) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                    ),
                                    modifier = Modifier.padding(start = 6.dp)
                                ) {
                                    Text(
                                        text = if (factCount > 0) "Facts ($factCount)" else "Facts",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (factCount > 0) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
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
                    }
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        }
    ) { innerPadding ->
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

            // 1. Sticky Header (D&D Mode) - Persistent Hero Status Pill or legacy PlayerStickyHeader
            if (isCampaignChat && vm.activePlayerState != null) {
                HeroStatusPill(
                    state = vm.activePlayerState!!,
                    onModifyHp = { delta -> vm.modifyHeroHp(delta) },
                    onModifyGold = { delta -> vm.modifyHeroGold(delta) },
                    onClick = { showSheet = true }
                )
                Spacer(Modifier.height(6.dp))
            } else if (isDndMode && liveSheet != null) {
                PlayerStickyHeader(sheet = liveSheet, onExpandClick = { showSheet = true })
                Spacer(Modifier.height(4.dp))
            } else if (isDndMode) {
                TextButton(onClick = { vm.createBlankSheet(); showSheet = true }) { Text("+ Add a character sheet") }
            }

            val groupedChatItems = remember(
                vm.messages.size,
                vm.messages.lastOrNull()?.text,
                vm.messages.lastOrNull()?.thinking,
                vm.messages.lastOrNull()?.stats,
                isDndMode
            ) {
                groupDndMessages(vm.messages, isDndMode)
            }

            // Message List

            LazyColumn(
                modifier = Modifier.weight(1f),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = groupedChatItems
                ) { chatItem ->
                    if (chatItem is DndChatItem.CombatGroup) {
                        CollapsibleCombatLogCard(sessionGroup = chatItem.sessionGroup)
                    } else if (chatItem is DndChatItem.SingleMessage) {
                        val m = chatItem.message
                        val isDndDm = (!m.fromUser && isDndMode)
                        val parsedReply = remember(m.text) { DmReplyParser.parse(m.text) }
                        val isRollResult = remember(m.text) { m.text.contains("[ROLL]") && m.fromUser }
                        val displayText = if (isDndDm) {
                            parsedReply.narration.ifEmpty { if (m.text.isEmpty() && !m.fromUser) "..." else m.text }
                        } else {
                            if (m.text.isEmpty() && !m.fromUser) "..." else m.text
                        }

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

                                val archivedConvPayload = if (!m.fromUser && m.stats == "ConversationCard") {
                                    remember(m.text) { com.dmgallery.campfire.dnd.ui.ArchivedConversationPayload.fromJsonString(m.text) }
                                } else null

                                if (archivedConvPayload != null) {
                                    com.dmgallery.campfire.dnd.ui.ArchivedConversationCard(
                                        payload = archivedConvPayload,
                                        onSpeak = { text, speaker -> vm.speakMessage(text, speakerName = speaker) },
                                        isSpeakingText = { text ->
                                            val clean = vm.voiceEngine.cleanTextForSpeech(text)
                                            vm.voiceEngine.isSpeaking && vm.voiceEngine.currentlySpeakingText == clean
                                        },
                                        onStopSpeaking = { vm.stopSpeaking() }
                                    )
                                } else if (displayText.isNotBlank() || m.imagePath.isNotBlank() || (m.stats.isNotBlank() && !m.stats.contains("Scribe:"))) {
                                    var showPromptDialog by remember(m.text, m.debugPrompt) { mutableStateOf(false) }
                                    if (showPromptDialog && m.debugPrompt.isNotBlank()) {
                                        val debugClipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                                        AlertDialog(
                                            onDismissRequest = { showPromptDialog = false },
                                            title = {
                                                Text(
                                                    "Exact Gemma Prompt",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            },
                                            text = {
                                                SelectionContainer {
                                                    Column(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .heightIn(max = 420.dp)
                                                            .verticalScroll(rememberScrollState())
                                                    ) {
                                                        Text(
                                                            text = m.debugPrompt,
                                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                                                        )
                                                    }
                                                }
                                            },
                                            confirmButton = {
                                                TextButton(onClick = {
                                                    debugClipboard.setText(androidx.compose.ui.text.AnnotatedString(m.debugPrompt))
                                                    showPromptDialog = false
                                                }) { Text("Copy") }
                                            },
                                            dismissButton = {
                                                TextButton(onClick = { showPromptDialog = false }) { Text("Close") }
                                            }
                                        )
                                    }
                                    val surfaceModifier = if (!m.fromUser && m.debugPrompt.isNotBlank()) {
                                        Modifier
                                            .fillMaxWidth()
                                            .combinedClickable(
                                                onClick = {},
                                                onLongClick = { showPromptDialog = true }
                                            )
                                    } else {
                                        Modifier.fillMaxWidth()
                                    }
                                    val bubbleBody: @Composable () -> Unit = {
                                        Surface(
                                            modifier = surfaceModifier,
                                            shape = RoundedCornerShape(0.dp),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                                            color = if (m.fromUser) {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.surface
                                            }
                                        ) {
                                            Column(modifier = Modifier.padding(12.dp)) {
                                                val speakerHeader = if (!m.fromUser && m.stats.startsWith("Speaker:")) {
                                                    m.stats.removePrefix("Speaker:").trim().takeIf { it.isNotBlank() }
                                                } else null
                                                if (speakerHeader != null) {
                                                    Text(
                                                        text = speakerHeader,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                    Spacer(Modifier.height(4.dp))
                                                }
                                                if (displayText.isNotBlank()) {
                                                    ChatMarkdownView(
                                                        markdown = displayText,
                                                        modifier = Modifier.fillMaxWidth(),
                                                        isFromUser = m.fromUser
                                                    )
                                                }
                                                if (m.imagePath.isNotBlank()) {
                                                    val attachFile = remember(m.imagePath) { File(m.imagePath) }
                                                    if (attachFile.exists()) {
                                                        Spacer(Modifier.height(8.dp))
                                                        val isImg = com.dmgallery.campfire.files.FileProcessor.isImageFile(attachFile.name, "")
                                                        if (isImg) {
                                                            AsyncImage(
                                                                model = attachFile,
                                                                contentDescription = "Attachment Image",
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .heightIn(max = 280.dp)
                                                                    .clip(RoundedCornerShape(4.dp)),
                                                                contentScale = ContentScale.FillWidth
                                                            )
                                                        } else {
                                                            val isPdf = attachFile.name.endsWith(".pdf", ignoreCase = true)
                                                            Surface(
                                                                shape = RoundedCornerShape(8.dp),
                                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .clickable {
                                                                        try {
                                                                            val uri = androidx.core.content.FileProvider.getUriForFile(
                                                                                ctx,
                                                                                "${ctx.packageName}.fileprovider",
                                                                                attachFile
                                                                            )
                                                                            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                                                                val mime = if (isPdf) "application/pdf" else "*/*"
                                                                                setDataAndType(uri, mime)
                                                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                                            }
                                                                            ctx.startActivity(viewIntent)
                                                                        } catch (_: Exception) {}
                                                                    }
                                                            ) {
                                                                Row(
                                                                    modifier = Modifier.padding(10.dp),
                                                                    verticalAlignment = Alignment.CenterVertically
                                                                ) {
                                                                    val isPdf = attachFile.name.endsWith(".pdf", ignoreCase = true)
                                                                    Text(if (isPdf) "\uD83D\uDCC4" else "\uD83D\uDCC1", fontSize = 22.sp)
                                                                    Spacer(Modifier.width(10.dp))
                                                                    Column(modifier = Modifier.weight(1f)) {
                                                                        Text(
                                                                            text = attachFile.name.substringAfterLast('_'),
                                                                            style = MaterialTheme.typography.bodyMedium,
                                                                            fontWeight = FontWeight.Medium,
                                                                            maxLines = 1
                                                                        )
                                                                        val sizeKb = attachFile.length() / 1024
                                                                        Text(
                                                                            text = if (isPdf) "PDF Document • $sizeKb KB (Tap to view)" else "Document File • $sizeKb KB (Tap to view)",
                                                                            style = MaterialTheme.typography.labelSmall,
                                                                            color = MaterialTheme.colorScheme.primary
                                                                        )
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                if (m.stats.isNotBlank() && !m.stats.contains("Scribe:") && !m.stats.startsWith("Speaker:")) {
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(
                                                        m.stats,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.outline
                                                    )
                                                }

                                                if (!m.fromUser && (displayText.contains("Tap to regenerate", ignoreCase = true) || m.stats.contains("Tap to regenerate", ignoreCase = true))) {
                                                    Spacer(Modifier.height(6.dp))
                                                    OutlinedButton(
                                                        onClick = { vm.regenerateMessage(m) },
                                                        enabled = !vm.busy,
                                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                                    ) {
                                                        Text("🔄 Tap to regenerate", style = MaterialTheme.typography.labelMedium)
                                                    }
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
                                                                    vm.speakMessage(displayText, speakerName = speakerHeader)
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

                                                if (m.fromUser && !isCampaignChat && selectedProfile?.sessionNotesEnabled != false && displayText.isNotBlank()) {
                                                    var userBubbleMenuExpanded by remember(m.text) { mutableStateOf(false) }
                                                    Box(modifier = Modifier.align(Alignment.End)) {
                                                        Text(
                                                            text = "⋮",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.outline,
                                                            modifier = Modifier
                                                                .padding(top = 2.dp)
                                                                .combinedClickable(
                                                                    onClick = { userBubbleMenuExpanded = true },
                                                                    onLongClick = {
                                                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                        userBubbleMenuExpanded = true
                                                                    }
                                                                )
                                                                .padding(horizontal = 4.dp)
                                                        )
                                                        DropdownMenu(
                                                            expanded = userBubbleMenuExpanded,
                                                            onDismissRequest = { userBubbleMenuExpanded = false }
                                                        ) {
                                                            DropdownMenuItem(
                                                                text = { Text("Mark as [OVERRIDE] fact") },
                                                                onClick = {
                                                                    userBubbleMenuExpanded = false
                                                                    vm.addManualSessionFact(displayText, asOverride = true)
                                                                }
                                                            )
                                                            DropdownMenuItem(
                                                                text = { Text("Add to Session Facts") },
                                                                onClick = {
                                                                    userBubbleMenuExpanded = false
                                                                    vm.addManualSessionFact(displayText, asOverride = false)
                                                                }
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (!m.fromUser && m.debugPrompt.isNotBlank()) {
                                        bubbleBody()
                                    } else {
                                        SelectionContainer { bubbleBody() }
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
                                            text = "âš”ï¸ Encounter: ${parsedReply.encounter}",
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
                                            text = "âš”ï¸ Encounter: " + encounterTags.joinToString(", ") { "${it.first} x${it.second}" },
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
                                            text = "ðŸ•Šï¸ Combat Ended",
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }

                                if (hasScribeUpdate) {
                                    AssistChip(
                                        onClick = { },
                                        label = { Text("ðŸ“ Notes updated") },
                                        colors = AssistChipDefaults.assistChipColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                                        )
                                    )
                                }

                                if (!isCampaignChat) {
                                    val savedNoteTitles = remember(m.stats) {
                                        m.stats.lines()
                                            .filter { it.trim().startsWith("Saved note:", ignoreCase = true) }
                                            .flatMap { line ->
                                                line.substringAfter(":").split(";").map { it.trim() }
                                            }
                                            .filter { it.isNotBlank() && !it.startsWith("Deleted ", ignoreCase = true) }
                                            .distinct()
                                    }
                                    val msgIdx = vm.messages.indexOf(m)
                                    val prevUserMsg = if (msgIdx > 0) vm.messages.getOrNull(msgIdx - 1)?.takeIf { it.fromUser } else null

                                    savedNoteTitles.forEach { noteTitle ->
                                        val matchedEntry = vm.kbEntries.firstOrNull {
                                            it.title.equals(noteTitle, ignoreCase = true)
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    val imgPath = prevUserMsg?.imagePath.orEmpty()
                                                    editingChatKbExtraData = buildMap {
                                                        put("chatId", vm.currentChatId)
                                                        if (imgPath.isNotBlank()) put("imagePath", imgPath)
                                                    }
                                                    editingChatKbEntry = matchedEntry ?: KbEntryEntity(
                                                        id = "",
                                                        kbId = GENERAL_KB_ID,
                                                        topic = "User Projects",
                                                        title = noteTitle,
                                                        content = if (prevUserMsg != null) "- ${prevUserMsg.text}" else "",
                                                        pinned = false,
                                                        createdAt = System.currentTimeMillis(),
                                                        updatedAt = System.currentTimeMillis(),
                                                        data = org.json.JSONObject(editingChatKbExtraData).toString()
                                                    )
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "📋 Saved Note: ${matchedEntry?.title ?: noteTitle}",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                    Text(
                                                        text = "${matchedEntry?.topic ?: "User Projects"} • Tap to view or edit",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.Default.Edit,
                                                    contentDescription = "Edit note",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }

                                    if (savedNoteTitles.isEmpty() && !vm.busy && displayText.length > 20 && prevUserMsg != null &&
                                        (prevUserMsg.imagePath.isNotBlank() || KbUtils.hasProjectIntent(prevUserMsg.text, prevUserMsg.imagePath.isNotBlank()))
                                    ) {
                                        val existingChatProj = vm.kbEntries.firstOrNull {
                                            it.topic.equals("User Projects", ignoreCase = true) &&
                                                    it.data.contains(vm.currentChatId)
                                        }
                                        AssistChip(
                                            onClick = {
                                                val chatTitle = vm.chats.firstOrNull { it.id == vm.currentChatId }?.title
                                                    ?.takeIf { it.isNotBlank() && !it.equals("New chat", ignoreCase = true) }
                                                    ?: "New Project"
                                                val imgPath = prevUserMsg.imagePath
                                                editingChatKbExtraData = buildMap {
                                                    put("chatId", vm.currentChatId)
                                                    if (imgPath.isNotBlank()) put("imagePath", imgPath)
                                                }
                                                editingChatKbEntry = existingChatProj?.copy(
                                                    content = KbUtils.mergeMarkdownContent(existingChatProj.content, "- ${prevUserMsg.text}")
                                                ) ?: KbEntryEntity(
                                                    id = "",
                                                    kbId = GENERAL_KB_ID,
                                                    topic = "User Projects",
                                                    title = chatTitle,
                                                    content = buildString {
                                                        append("- **Update**: ${prevUserMsg.text.trim()}")
                                                        if (imgPath.isNotBlank()) {
                                                            append("\n- **Jobsite Photo**: Attached photo (${File(imgPath).name})")
                                                        }
                                                    },
                                                    pinned = false,
                                                    createdAt = System.currentTimeMillis(),
                                                    updatedAt = System.currentTimeMillis(),
                                                    data = org.json.JSONObject(editingChatKbExtraData).toString()
                                                )
                                            },
                                            label = {
                                                Text(
                                                    if (existingChatProj != null) "📋 Update Project Note: ${existingChatProj.title}"
                                                    else "➕ Save as Project Note"
                                                )
                                            },
                                            colors = AssistChipDefaults.assistChipColors(
                                                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }

            }
            }
            }

            // Campaign build banner lives outside the LazyColumn: as a lazy item it was
            // declared once per message, which duplicated its key and crashed chat opening.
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

            var showCustomActionDialog by remember { mutableStateOf(false) }
            var customActionInitialText by remember { mutableStateOf("") }

            editingChatKbEntry?.let { entry ->
                key(entry.id.ifBlank { entry.title }) {
                    KbEntryDialog(
                        entry = entry,
                        relations = vm.activeRelations,
                        onDeleteRelation = { id -> vm.deleteRelation(id) },
                        onRename = { newTitle, newTopic ->
                            if (entry.id.isNotBlank()) {
                                vm.renameKbEntry(entry.id, newTitle, newTopic)
                            }
                        },
                        onDismiss = {
                            editingChatKbEntry = null
                            editingChatKbExtraData = emptyMap()
                        },
                        onSave = { topic, title, content, pinned ->
                            vm.saveKbEntry(
                                existingId = entry.id.ifBlank { null },
                                topic = topic,
                                title = title,
                                content = content,
                                pinned = pinned,
                                extraData = editingChatKbExtraData
                            )
                            editingChatKbEntry = null
                            editingChatKbExtraData = emptyMap()
                        }
                    )
                }
            }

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

            // 1.75. Room Lockout Banner (explains why rooms are locked and how to lift it)
            if (isDndMode && !vm.authorityLockoutBanner.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = vm.authorityLockoutBanner.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            // 2. Action Dock (D&D Mode — only shown for pending rolls or downed saves/recovery)
            if (isDndMode) {
                val latestMsgText = vm.messages.lastOrNull()?.text.orEmpty()
                val parsedReply = remember(latestMsgText) { DmReplyParser.parse(latestMsgText) }

                DndActionDock(
                    vm = vm,
                    parsedReply = parsedReply,
                    forceCollapsed = (!isAtBottom || vm.busy),
                    onSelectRollChip = { skill, difficulty ->
                        if (vm.ready && !vm.busy) {
                            pendingRollRequest = skill
                            pendingRollDifficulty = difficulty
                            pendingRollActionContext = parsedReply.narration
                        }
                    },
                    enabled = vm.ready && !vm.busy
                )
            }

            // Input Bar â€” always shown. The D&D action dock supplements the composer, it must
            // never replace it, or a campaign/assistant chat ends up with no way to type.
            val shouldShowInputBar = true

            if (shouldShowInputBar) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    val pendingInfo = vm.pendingAttachmentInfo
                    val pendingPath = vm.pendingAttachmentPath
                    if (pendingInfo != null || !pendingPath.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val isImg = pendingInfo?.isImage == true || (pendingInfo == null && File(pendingPath.orEmpty()).exists() && com.dmgallery.campfire.files.FileProcessor.isImageFile(File(pendingPath.orEmpty()).name, ""))
                            if (isImg) {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    AsyncImage(
                                        model = File(pendingPath.orEmpty()),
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
                            } else {
                                val fileName = pendingInfo?.originalName ?: File(pendingPath.orEmpty()).name
                                val summary = pendingInfo?.summary ?: "${File(pendingPath.orEmpty()).length() / 1024} KB"
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val isPdf = fileName.endsWith(".pdf", ignoreCase = true)
                                        Text(text = if (isPdf) "\uD83D\uDCC4" else "\uD83D\uDCC1", fontSize = 20.sp)
                                        Spacer(Modifier.width(8.dp))
                                        Column {
                                            Text(
                                                text = fileName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                            Text(
                                                text = summary,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        if (pendingInfo?.extractedText?.isNotBlank() == true) {
                                            TextButton(
                                                onClick = { vm.ocrViewerAttachment = pendingInfo },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                            ) {
                                                Text("View OCR", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                        IconButton(
                                            onClick = { vm.clearPendingAttachment() },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Remove attachment",
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Tool suggestion bubble
                    val activeSuggestion = vm.pendingToolSuggestion
                    if (activeSuggestion != null) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            tonalElevation = 3.dp,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when (activeSuggestion.iconName) {
                                        "palette" -> "🎨"
                                        "alarm" -> "⏰"
                                        "code" -> "💻"
                                        "search" -> "🌐"
                                        "library" -> "📚"
                                        else -> "🛠️"
                                    },
                                    fontSize = 24.sp
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = activeSuggestion.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        text = activeSuggestion.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Button(
                                    onClick = {
                                        val promptToRun = activeSuggestion.actionPrompt
                                        vm.pendingToolSuggestion = null
                                        if (activeSuggestion.category == "Image Generation") {
                                            val genPrompt = promptToRun.removePrefix("Generate an image:").trim()
                                            vm.generateAndSaveImage(genPrompt, vm.currentChatId)
                                        } else {
                                            vm.send(promptToRun)
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Use Tool", style = MaterialTheme.typography.labelMedium)
                                }
                                Spacer(Modifier.width(4.dp))
                                IconButton(
                                    onClick = { vm.pendingToolSuggestion = null },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Dismiss",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Separate expandable NPC Conversation Card (isolated from main D&D narration chat, like CombatScreen)
                    val inExpandedConv = isCampaignChat && !vm.activeConversationNpcName.isNullOrBlank() && vm.conversationCardExpanded
                    if (isCampaignChat && !vm.activeConversationNpcName.isNullOrBlank()) {
                        com.dmgallery.campfire.dnd.ui.NpcConversationCard(
                            npcName = vm.activeConversationNpcName!!,
                            lines = vm.conversationBubbles,
                            busy = vm.conversationBusy,
                            expanded = vm.conversationCardExpanded,
                            onToggleExpand = { vm.toggleConversationCardExpanded() },
                            onSend = { msg -> vm.sendConversationMessage(msg) },
                            onLeave = { vm.exitActiveConversation() },
                            onSpeak = { text, speaker -> vm.speakMessage(text, speakerName = speaker) },
                            isSpeakingText = { text ->
                                val clean = vm.voiceEngine.cleanTextForSpeech(text)
                                vm.voiceEngine.isSpeaking && vm.voiceEngine.currentlySpeakingText == clean
                            },
                            onStopSpeaking = { vm.stopSpeaking() }
                        )
                    }

                    if (!inExpandedConv) Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!isCampaignChat) {
                            IconButton(
                                onClick = {
                                    showAttachmentDialog = true
                                },
                                enabled = vm.ready && !vm.busy,
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Attach photo or file",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                        }

                        val haptic = LocalHapticFeedback.current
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

                        fun startSttListening() {
                            val hasPermission = ContextCompat.checkSelfPermission(
                                ctx,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasPermission) {
                                vm.voiceEngine.startListening(
                                    onResult = { spokenText ->
                                        input = if (input.isBlank()) spokenText else "$input $spokenText"
                                    },
                                    onError = { err ->
                                        vm.status = err
                                    }
                                )
                            } else {
                                recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }

                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusRequester)
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                        val longPressTimeout = viewConfiguration.longPressTimeoutMillis
                                        val upOrCancel = withTimeoutOrNull(longPressTimeout) {
                                            waitForUpOrCancellation(pass = PointerEventPass.Initial)
                                        }
                                        if (upOrCancel == null) {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            startSttListening()
                                            waitForUpOrCancellation(pass = PointerEventPass.Initial)
                                            if (vm.voiceEngine.isListening) {
                                                vm.voiceEngine.stopListening()
                                            }
                                        }
                                    }
                                },
                            enabled = vm.ready && !vm.busy,
                            placeholder = {
                                Text(
                                    if (vm.voiceEngine.isListening) "🎙️ Listening... Release to finish"
                                    else "Type a message... (Hold to speak)"
                                )
                            },
                            leadingIcon = if (vm.voiceEngine.isListening) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Mic,
                                        contentDescription = "Listening",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            } else null,
                            trailingIcon = if (isCampaignChat || isDndMode) {
                                {
                                    IconButton(
                                        onClick = { showJournalModal = true },
                                        enabled = vm.ready
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                            contentDescription = "Open Campaign Journal",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            } else null,
                            shape = RoundedCornerShape(24.dp)
                        )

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


    val panelSheet = vm.sheet
    if (showSheet && panelSheet != null) {
        val inActiveCombat = vm.combatState.active
        CharacterSheetPanel(
            vm = vm,
            sheet = panelSheet,
            inCombat = inActiveCombat,
            enabled = vm.ready && !vm.busy,
            onDismiss = { showSheet = false },
            onRollSkill = { skill ->
                pendingRollRequest = skill
                pendingRollDifficulty = Difficulty.MEDIUM
                pendingRollActionContext = ""
            },
            onAttack = { atk ->
                if (inActiveCombat) {
                    val target = vm.combatState.enemies.firstOrNull { !it.isDown }
                    if (target != null) {
                        vm.doTurnAction { s -> CombatTurns.playerAttack(vm.combatState, vm.turnState, s, atk, target.id) }
                    }
                } else {
                    vm.send("I attack with my ${atk.name}.")
                }
            },
            onCastSpell = { sp ->
                if (inActiveCombat) {
                    val target = vm.combatState.enemies.firstOrNull { !it.isDown }
                    vm.doTurnAction { s -> CombatTurns.castSpell(vm.combatState, vm.turnState, s, sp, target?.id) }
                } else {
                    vm.updateSheet { s -> if (sp.level >= 1) s.useSlot(sp.level) else s }
                    vm.send("I cast ${sp.name}.")
                }
            },
            onUseItem = { item ->
                if (inActiveCombat) {
                    vm.doTurnAction { s -> CombatTurns.useItem(vm.combatState, vm.turnState, s, item) }
                } else {
                    vm.send("I use ${item.name}.")
                }
            },
            onDropItem = { item ->
                vm.updateSheet { s -> s.withoutItem(ItemEntry(item.name, 1)) }
            },
            onShortRest = { count -> vm.takeShortRest(count) },
            onLongRest = { vm.takeLongRest() },
            onUseFeature = { feat ->
                if (inActiveCombat) {
                    vm.doTurnAction { s -> CombatTurns.useFeature(vm.combatState, vm.turnState, s, feat.name) }
                } else {
                    vm.send("I use ${feat.name}.")
                }
            },
            onUseFeatureOption = { feat, opt ->
                if (inActiveCombat) {
                    vm.doTurnAction { s -> CombatTurns.useFeature(vm.combatState, vm.turnState, s, feat.name, opt) }
                } else {
                    vm.send("I use ${feat.name} ($opt).")
                }
            }
        )
    }

    if (showJournalModal) {
        var modalQuests by remember { mutableStateOf<List<QuestJournalItem>?>(null) }
        var modalPeople by remember { mutableStateOf<List<NpcJournalItem>?>(null) }
        var modalCrawl by remember { mutableStateOf<ActiveCrawlState?>(null) }
        var modalMapSnapshot by remember { mutableStateOf<TieredMapSnapshot?>(null) }
        var modalPinVersion by remember { mutableStateOf(0) }

        LaunchedEffect(vm.currentCampaignId, vm.kbEntries.size, vm.sheet, modalPinVersion) {
            val cid = vm.currentCampaignId ?: return@LaunchedEffect
            modalQuests = vm.storyRepository.getJournalQuests(cid)
            modalPeople = vm.storyRepository.getJournalPeople(cid)
            modalCrawl = vm.storyRepository.getActiveCrawlState(cid)
            modalMapSnapshot = vm.storyRepository.getTieredMapSnapshot(cid)
        }

        DndJournalScreen(
            entries = vm.kbEntries,
            onDismiss = { showJournalModal = false },
            storyQuests = modalQuests,
            storyPeople = modalPeople,
            activeCrawl = modalCrawl,
            onPinQuest = { qId ->
                val cid = vm.currentCampaignId
                if (cid != null) {
                    vm.scope.launch {
                        vm.storyRepository.setPinnedQuest(cid, qId)
                        modalPinVersion++
                    }
                }
            },
            mapSnapshot = modalMapSnapshot,
            onTravelToLocation = { node ->
                showJournalModal = false
                vm.send("Head to ${node.name}.")
            }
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

    if (showAttachmentDialog) {
        AlertDialog(
            onDismissRequest = { showAttachmentDialog = false },
            title = { Text("Add Attachment") },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    ListItem(
                        headlineContent = { Text("Photo Library") },
                        supportingContent = { Text("Upload an image from gallery") },
                        leadingContent = { Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable {
                            showAttachmentDialog = false
                            pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    )
                    ListItem(
                        headlineContent = { Text("Take Photo") },
                        supportingContent = { Text("Capture with device camera") },
                        leadingContent = { Icon(Icons.Default.CameraAlt, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable {
                            showAttachmentDialog = false
                            launchCamera()
                        }
                    )
                    ListItem(
                        headlineContent = { Text("Attach Document / File") },
                        supportingContent = { Text("PDF, text, code, docx, or data file") },
                        leadingContent = { Icon(Icons.Default.AttachFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable {
                            showAttachmentDialog = false
                            pickDocument.launch(arrayOf("*/*"))
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAttachmentDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDiceRollDialog) {
        DiceRollDialog(
            hero = vm.activePlayerState,
            onDismiss = { showDiceRollDialog = false },
            onRollSubmitted = { rollMsg ->
                showDiceRollDialog = false
                vm.send(rollMsg)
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

    // Coding Approval Gate Dialog in main chat
    com.dmgallery.campfire.coding.CodingApprovalDialog(gate = vm.codingApprovalGate)

    // Clarification Questions Sheet in main chat
    val activeClarify = vm.pendingClarifyRequest
    if (activeClarify != null) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { vm.pendingClarifyRequest = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                com.dmgallery.campfire.estimator.ui.ClarifyQuestionsScreen(
                    questionSet = activeClarify.questionSet,
                    onBack = { vm.pendingClarifyRequest = null },
                    skipAllLabel = if (activeClarify.questionSet.questions.size > 1) "Skip all" else "Skip",
                    finishAnsweredLabel = "Send",
                    finishSkipLabel = "Skip",
                    onSkipAll = { vm.pendingClarifyRequest = null },
                    onGenerate = { answers ->
                        vm.pendingClarifyRequest = null
                        if (answers.isNotEmpty()) {
                            val formattedAnswers = buildString {
                                answers.forEach { (qId, ans) ->
                                    val q = activeClarify.questionSet.questions.firstOrNull { it.id == qId }
                                    val label = ans.custom?.ifBlank { null }
                                        ?: q?.options?.firstOrNull { it.value == ans.value }?.label
                                        ?: ans.value
                                    val heading = q?.prompt ?: qId
                                    append("$heading: $label\n")
                                }
                            }.trim()
                            if (formattedAnswers.isNotBlank()) {
                                vm.send(formattedAnswers)
                            }
                        }
                    }
                )
            }
        }
    }

    // Session Facts Dialog (per-chat pinned facts; long-press a fact to toggle [OVERRIDE])
    if (vm.showSessionFactsDialog) {
        SessionFactsDialog(
            notes = vm.currentSessionNotes,
            onDismiss = { vm.showSessionFactsDialog = false },
            onToggleOverride = { idx -> vm.toggleSessionFactOverride(idx) },
            onDeleteLine = { idx -> vm.deleteSessionFactLine(idx) },
            onAddFact = { fact, asOverride -> vm.addManualSessionFact(fact, asOverride) },
            onClearAll = { vm.updateSessionNotes("") }
        )
    }

    // OCR Viewer Sheet for attachments
    val viewingAttachment = vm.ocrViewerAttachment
    if (viewingAttachment != null) {
        AlertDialog(
            onDismissRequest = { vm.ocrViewerAttachment = null },
            title = {
                Text(
                    text = "OCR Text — ${viewingAttachment.originalName}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    if (viewingAttachment.extractedText.isNotBlank()) {
                        SelectionContainer {
                            Text(
                                text = viewingAttachment.extractedText,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                            )
                        }
                    } else {
                        Text(
                            text = "No text extracted from this attachment.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.ocrViewerAttachment = null }) {
                    Text("Close")
                }
            }
        )
    }
}
}
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SessionFactsDialog(
    notes: String,
    onDismiss: () -> Unit,
    onToggleOverride: (Int) -> Unit,
    onDeleteLine: (Int) -> Unit,
    onAddFact: (String, Boolean) -> Unit,
    onClearAll: () -> Unit
) {
    val lines = remember(notes) {
        notes.lines().map { it.trim() }.filter { it.isNotBlank() }
    }
    var newFactText by remember { mutableStateOf("") }
    var newAsOverride by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = "Session Facts",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Long-press a fact to toggle [OVERRIDE]",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (lines.isEmpty()) {
                    Text(
                        text = "No session facts yet. Concrete facts you mention in chat are added automatically when idle, or add one below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    lines.forEachIndexed { idx, line ->
                        val isOverride = SessionFactsScribe.isOverrideLine(line)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isOverride) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (isOverride) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onToggleOverride(idx)
                                    }
                                )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = line.removePrefix("- ").trim(),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isOverride) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { onDeleteLine(idx) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Delete fact",
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.outline
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()

                OutlinedTextField(
                    value = newFactText,
                    onValueChange = { newFactText = it },
                    label = { Text("Add fact (e.g. 28x64 house, 50 psf snow)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = newAsOverride,
                            onCheckedChange = { newAsOverride = it }
                        )
                        Text("Tag [OVERRIDE]", style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = {
                            if (newFactText.isNotBlank()) {
                                onAddFact(newFactText, newAsOverride)
                                newFactText = ""
                                newAsOverride = false
                            }
                        },
                        enabled = newFactText.isNotBlank(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Add")
                    }
                }
            }
        },
        dismissButton = {
            if (lines.isNotEmpty()) {
                TextButton(onClick = onClearAll) {
                    Text("Clear All", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}

