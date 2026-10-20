package com.dmgallery.campfire

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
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
const val SYSTEM_PROMPT = "You are Campfire, a helpful AI assistant. Use the offline Kiwix library reference knowledge provided in the chat context to answer questions accurately and comprehensively. Be helpful, friendly, and keep answers concise."

enum class AppScreen {
    HOME,
    CHAT,
    CREATE_PROFILE,
    RECENT_CHATS,
    MODEL_MANAGER,
    KIWIX_LIBRARY,
    KB_BROWSER,

    DND_LIST,

    DND_CAMPAIGN,
    DND_BUILDER,
    DND_BUILDING,
    LOCAL_DREAM
}

data class ChatMessage(val fromUser: Boolean, val text: String, val stats: String = "", val thinking: String = "")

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
    private val campaignDao = database.campaignDao()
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
    private var buildJob: Job? = null

    private fun stepsFromState(state: String): List<BuildStep> {
        val done = HashSet<String>()
        try {
            JSONObject(state.ifBlank { "{}" }).optJSONArray("done")?.let {
                for (i in 0 until it.length()) done.add(it.getString(i))
            }
        } catch (t: Throwable) { }
        return CampaignBuilder.ROUNDS.map { BuildStep(it.id, it.label, if (it.id in done) 2 else 0) }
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
                call = { system, input, s -> builderCall(e, system, input, s) },
                onStep = { stepId, st ->
                    buildSteps = buildSteps.map { if (it.id == stepId) it.copy(state = st) else it }
                }
            )
            builder.run(id)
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
            buildFinished = c != null && !c.buildIncomplete()
        }
    }

    fun cancelBuild() {
        buildJob?.cancel()
    }

    fun startBuiltCampaign(campaignId: String) {
        if (busy || buildRunning) return
        scope.launch {
            try {
                val camp = campaignDao.getById(campaignId) ?: return@launch
                val opening = try {
                    JSONObject(camp.buildState.ifBlank { "{}" }).optString("opening")
                } catch (t: Throwable) { "" }
                val now = System.currentTimeMillis()
                val chatId = java.util.UUID.randomUUID().toString()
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
                        text = opening.ifBlank { "The story begins." },
                        createdAt = now + 1
                    )
                )
                selectCampaign(campaignId)
                openChat(chatId)
            } catch (t: Throwable) {
                status = "Could not start the campaign: ${t.message}"
            }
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

    fun setProfileKiwixEnabled(enabled: Boolean) {
        profileKiwixEnabledDraft = enabled
    }

    fun setProfileKiwixCategories(categories: String) {
        profileKiwixCategoriesDraft = categories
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
    var activeLoadedModelName by mutableStateOf(MODEL_FILE)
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
        private set
    var ready by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private val kiwixSources = mutableListOf<String>()
    private var lastBudgetChars = 8000

    private var engineCtx = DndConfig.CONTEXT_WINDOW

    init {
        refreshInstalledModels()

        // Observe saved chats
        scope.launch {
            chatDao.observeGeneral().collect { savedChats ->
                chats = savedChats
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
                if (generalProfile == null || generalProfile.systemPrompt == "You are Campfire's practical assistant and friendly chatbot. Help out in any way asked. Keep answers concise." || generalProfile.systemPrompt.contains("construction")) {
                    profileDao.save(
                        ProfileEntity(
                            id = "general",
                            name = "Chat",
                            systemPrompt = "You are Campfire, a helpful AI assistant. Be helpful, friendly, and keep answers concise.",
                            createdAt = generalProfile?.createdAt ?: System.currentTimeMillis(),
                            temperature = generalProfile?.temperature ?: 0.7f,
                            topK = generalProfile?.topK ?: 40,
                            topP = generalProfile?.topP ?: 0.95f,
                            maxTokens = generalProfile?.maxTokens ?: 1024,
                            contextWindowSize = generalProfile?.contextWindowSize ?: 8192,
                            thinkingEnabled = generalProfile?.thinkingEnabled ?: false,
                            mtpEnabled = generalProfile?.mtpEnabled ?: false,
                            kiwixEnabled = generalProfile?.kiwixEnabled ?: false,
                            kiwixCategories = generalProfile?.kiwixCategories ?: ""
                        )
                    )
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
                val context = getApplication<Application>()
                val modelsDir = context.getExternalFilesDir(null)
                val defaultFile = File(modelsDir, MODEL_FILE)
                val targetFile = if (defaultFile.exists()) {
                    defaultFile
                } else {
                    modelsDir?.listFiles()?.firstOrNull { it.name.endsWith(".litertlm") } ?: defaultFile
                }

                if (!targetFile.exists()) {
                    status = "Model file not found. Please download one in Model Manager."
                    return@launch
                }

                activeLoadedModelName = targetFile.name
                profiles = profileDao.observeAll().first()
                val activeProf = profiles.firstOrNull { it.id == currentProfileId }
                val ctxSize = activeProf?.contextWindowSize ?: 4096
                engineCtx = ctxSize
                val e = Engine(
                    EngineConfig(
                        modelPath = targetFile.absolutePath,
                        backend = Backend.GPU(),
                        maxNumTokens = ctxSize,
                        cacheDir = context.cacheDir.path
                    )
                )

                e.initialize()
                engine = e
                conversation = newConversation(e)
                status = "Ready"
                ready = true
            } catch (t: Throwable) {
                status = "ERROR: ${t::class.simpleName}: ${t.message}"
            }
        }

    }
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
                val total = unsummarized.sumOf { it.text.length + 20 }
                if (total <= lastBudgetChars * DndConfig.SUMMARY_TRIGGER_RATIO) break

                val keep = trimToBudget(unsummarized, (lastBudgetChars * DndConfig.SUMMARY_KEEP_RATIO).toInt())
                val old = unsummarized.take(unsummarized.size - keep.size)
                if (old.isEmpty()) break

                val batch = ArrayList<MessageEntity>()
                var used = 0
                for (m in old) {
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

    fun refreshInstalledModels() {
        val context = getApplication<Application>()
        val dir = context.getExternalFilesDir(null)
        installedModels = dir?.listFiles { file ->
            file.isFile && (file.name.endsWith(".litertlm") || file.name.endsWith(".bin") || file.name.endsWith(".tflite") || file.name.endsWith(".safetensors"))
        }?.toList() ?: emptyList()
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
                val e = Engine(
                    EngineConfig(
                        modelPath = file.absolutePath,
                        backend = Backend.GPU(),
                        maxNumTokens = ctxSize,
                        cacheDir = context.cacheDir.path
                    )
                )
                e.initialize()
                engine = e
                activeLoadedModelName = file.name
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
    private suspend fun newConversation(
        e: Engine,
        history: List<MessageEntity> = emptyList(),
        profileId: String = currentProfileId
    ): Conversation {
        val selectedProfile = profiles.firstOrNull { it.id == profileId }
        val campaign = currentCampaignId?.let { campaignDao.getById(it) }
        val toolKbId = campaign?.let { campaignKbId(it.id) } ?: GENERAL_KB_ID
        var prompt = when {
            campaign != null && profileId == HELPER_PROFILE_ID -> DndConfig.HELPER_PROMPT
            campaign != null -> DndConfig.DM_PROMPT
            else -> selectedProfile?.systemPrompt ?: SYSTEM_PROMPT
        }
        val kiwixEnabled = selectedProfile?.kiwixEnabled == true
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
        if (KB_TEST_ENABLED && campaign == null) {
                        prompt += "\n\nYou also have the user's saved notes, with tools kbSearch and kbRead. " +
                                "When the user asks about their own projects, setup, preferences, or something they told you before, " +
                                "call kbSearch first with 1 to 4 keywords, then call kbRead on the best match if you need the full note. " +
                                "Answer from the notes, and say so if the notes do not cover it. " +
                                "Do not use the notes for general knowledge questions."



        }
        if (campaign != null) {
            prompt += "\n\n=== CAMPAIGN: ${campaign.name} ===\n${campaign.premise}"
            val pinned = kbEntryDao.getPinned(toolKbId)
            if (pinned.isNotEmpty()) {
                val notes = pinned.joinToString("\n\n") { "## ${it.title}\n${it.content}" }.take(6000)
                prompt += "\n\n=== CAMPAIGN NOTES (always true) ===\n$notes"
            }
            val others = kbEntryDao.getAllForKb(toolKbId).filter { !it.pinned }
            if (others.isNotEmpty()) {
                val index = others.joinToString("\n") { "- ${it.title} [${it.topic}]" }.take(2000)
                prompt += "\n\n=== NOTES INDEX (titles only; the details arrive with each turn when relevant) ===\n$index"
            }
            prompt += "\n\nWhenever a person, place, or faction from the notes appears in a scene, use its name and details exactly as written, " +
                    "and never rename it or invent a different version. Introduce NPCs by the name the notes give as soon as the scene allows. " +
                    "For anything deeper, call kbSearch with 1 to 4 keywords, then kbRead."
        }

        val dnd = if (campaign != null) {
            if (profileId == HELPER_PROFILE_ID) DndConfig.DM_HELPER else DndConfig.DM_PLAY
        } else null
        val thinkingEnabled = dnd?.thinking ?: selectedProfile?.thinkingEnabled ?: true
        val mtpEnabled = selectedProfile?.mtpEnabled ?: true
        val temperature = dnd?.temperature ?: selectedProfile?.temperature ?: 0.7f
        val topK = dnd?.topK ?: selectedProfile?.topK ?: 40
        val topP = dnd?.topP ?: selectedProfile?.topP ?: 0.95f
        val maxTokens = dnd?.maxTokens ?: selectedProfile?.maxTokens ?: 1024
        val chatRow = chatDao.getById(currentChatId)
        val summary = chatRow?.summary.orEmpty()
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
        android.util.Log.d(
            "Context",
            "budgetChars=$budgetChars recent=${recentHistory.size} of ${history.size} summaryChars=${summary.length}"
        )

        return e.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(prompt),
                initialMessages = recentHistory.map { saved ->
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
                    if (kiwixEnabled) {
                        add(
                            tool(
                                KiwixTools(
                                    allowedCategories = allowedCategories,
                                    loadCategoryMap = {
                                        kiwixBookDao.getAllList().associate { it.bookName to it.category }
                                    },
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
                        )
                    }
                    if (KB_TEST_ENABLED || campaign != null) {
                        add(
                            tool(
                                KbTools(
                                    kbId = toolKbId,
                                    dao = kbEntryDao,
                                    onSources = { q, titles ->
                                        synchronized(kiwixSources) {
                                            kiwixSources.add(
                                                when (q) {
                                                    "read" -> "Read note: ${titles.joinToString("; ")}"
                                                    "write" -> "Note ${titles.joinToString("; ")}"
                                                    else -> "Notes search \"$q\": " +
                                                            if (titles.isEmpty()) "no notes found" else titles.joinToString("; ")
                                                }
                                            )
                                        }
                                    },
                                    requestApproval = { proposal ->
                                        if (campaign != null) {
                                            KbDecision(true, proposal.topic, proposal.title, proposal.content)
                                        } else {
                                            requestKbApproval(proposal)
                                        }

                                    },
                                            allowWrites = campaign == null || profileId == HELPER_PROFILE_ID
                                )
                            )
                        )
                    }
                }
            )
        )
    }
    fun send(text: String) {
        val conv = conversation ?: return
        if (busy || text.isBlank()) return

        busy = true

        val userMessageId = java.util.UUID.randomUUID().toString()
        val assistantMessageId = java.util.UUID.randomUUID().toString()
        val chatId = currentChatId
        val now = System.currentTimeMillis()

        messages.add(ChatMessage(true, text))
        messages.add(ChatMessage(false, ""))

        val replyIdx = messages.lastIndex

        scope.launch {
            try {
                messageDao.save(
                    MessageEntity(
                        id = userMessageId,
                        chatId = chatId,
                        fromUser = true,
                        text = text,
                        createdAt = now
                    )
                )

                messageDao.save(
                    MessageEntity(
                        id = assistantMessageId,
                        chatId = chatId,
                        fromUser = false,
                        text = "",
                        createdAt = System.currentTimeMillis(),

                    )
                )

                val existing = chatDao.getById(chatId)
                val needsTitle = existing == null || existing.title == "New chat"
                chatDao.save(
                    ChatEntity(
                        id = chatId,
                        title = if (needsTitle) text.take(50) else existing?.title ?: text.take(50),
                        profileId = currentProfileId,
                        createdAt = existing?.createdAt ?: now,
                        updatedAt = System.currentTimeMillis(),
                        campaignId = existing?.campaignId ?: currentCampaignId,
                        summary = existing?.summary ?: "",
                        summarizedUpTo = existing?.summarizedUpTo ?: 0L
                    )
                )

                // Retrieve active profile to check Kiwix settings
                val activeProfile = currentProfileId?.let { profileDao.getById(it) }

                var finalPrompt = text

                var thought = ""

                var reply = ""
                try {
                    val t0 = System.currentTimeMillis()
                    var first = -1L

                    synchronized(kiwixSources) { kiwixSources.clear() }
                    val campaignIdNow = currentCampaignId
                    if (campaignIdNow != null) {
                        val (refText, refLabels) = campaignContextFor(campaignIdNow, text)
                        if (refText.isNotBlank()) {
                            finalPrompt = text + "\n\n" + refText
                            synchronized(kiwixSources) {
                                kiwixSources.add("Campaign notes loaded: " + refLabels.joinToString("; "))
                            }
                        }
                    }
                    conv.sendMessageAsync(finalPrompt).collect { chunk ->
                        if (first < 0) first = System.currentTimeMillis() - t0
                        reply += chunk.toString()
                        val t = chunk.channels["thought"].orEmpty()
                        if (t.isNotEmpty()) {
                            thought = if (thought.isNotEmpty() && t.startsWith(thought)) t else thought + t
                        }
                        messages[replyIdx] = messages[replyIdx].copy(text = reply, thinking = thought)
                    }

                    val total = System.currentTimeMillis() - t0
                    val sourcesNote = if (activeProfile?.kiwixEnabled == true || KB_TEST_ENABLED) {
                        synchronized(kiwixSources) {
                            if (kiwixSources.isEmpty()) "No library search this turn"
                            else kiwixSources.joinToString("\n")
                        }
                    } else ""
                    val stats = "first text $first ms, total $total ms" +
                            if (sourcesNote.isNotBlank()) "\n$sourcesNote" else ""
                    messages[replyIdx] = messages[replyIdx].copy(stats = stats)

                    messageDao.save(
                        MessageEntity(
                            id = assistantMessageId,
                            chatId = chatId,
                            fromUser = false,
                            text = reply,
                            stats = stats,
                            createdAt = now + 1,
                            thinking = thought
                        )
                    )
                    suspend fun scribeCall(e: Engine, input: String): String {
                        val s = DndConfig.SCRIBE
                        var out = ""
                        e.createConversation(
                            ConversationConfig(
                                systemInstruction = Contents.of(DndConfig.SCRIBE_PROMPT),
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

                    suspend fun runScribe(chatId: String, playerText: String, dmReply: String): List<String> {
                        val e = engine ?: return emptyList()
                        val campaignId = currentCampaignId ?: return emptyList()
                        if (!DndConfig.SCRIBE_ENABLED || currentProfileId == HELPER_PROFILE_ID) return emptyList()
                        if (dmReply.isBlank() || dmReply.contains("[ERROR:")) return emptyList()
                        val kbId = campaignKbId(campaignId)

                        return try {
                            status = "Updating campaign notes..."
                            val all = kbEntryDao.getAllForKb(kbId)
                            val scene = all.firstOrNull { it.topic == "Scene" }
                            val others = all.filter { it.topic != "Scene" && !it.topic.startsWith("DM Only", ignoreCase = true) }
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
                                append("\n\nWrite the update blocks now, or NONE.")
                            }

                            var out = scribeCall(e, input)
                            var blocks = NoteFormat.parsePatch(out)
                            val saidNone = out.trim('.', ' ', '\n').equals("NONE", ignoreCase = true)
                            if (blocks.isEmpty() && out.isNotBlank() && !saidNone) {
                                out = scribeCall(
                                    e,
                                    input + "\n\nYour last answer was not in the required format. Output only update blocks, or the single word NONE."
                                )
                                blocks = NoteFormat.parsePatch(out)
                            }
                            if (blocks.isEmpty()) {
                                android.util.Log.d("Scribe", "nothing to apply. raw=${out.take(300)}")
                                return emptyList()
                            }
                            val changes = ScribeApplier(kbEntryDao).apply(kbId, blocks)
                            android.util.Log.d("Scribe", "raw=${out.take(500)} changes=$changes")
                            changes
                        } catch (t: Throwable) {
                            android.util.Log.d("Scribe", "failed: ${t.message}")
                            emptyList()
                        } finally {
                            if (status.startsWith("Updating campaign notes")) status = "Ready"
                        }
                    }

// Rebuild the conversation from the clean saved messages so
                    val scribeChanges = runScribe(chatId, text, reply)
                    if (scribeChanges.isNotEmpty()) {
                        val newStats = stats + "\n" + scribeChanges.take(6).joinToString("\n") { "Scribe: $it" }
                        messages[replyIdx] = messages[replyIdx].copy(stats = newStats)
                        messageDao.save(
                            MessageEntity(
                                id = assistantMessageId,
                                chatId = chatId,
                                fromUser = false,
                                text = reply,
                                stats = newStats,
                                createdAt = now + 1
                            )
                        )
                    }
// article text from the Kiwix tool is dropped before the next question
                    rebuildContext(chatId)
                    if (needsTitle) {
                        val title = generateTitle(text, reply)
                        if (title.isNotBlank()) {
                            chatDao.getById(chatId)?.let { chatDao.save(it.copy(title = title)) }
                        }
                    }
                } catch (t: Throwable) {
                    reply += "\n[ERROR: ${t::class.simpleName}: ${t.message}]"
                    messages[replyIdx] = messages[replyIdx].copy(text = reply)

                    messageDao.save(
                        MessageEntity(
                            id = assistantMessageId,
                            chatId = chatId,
                            fromUser = false,
                            text = reply,
                            createdAt = now + 1,
                            thinking = thought
                        )
                    )
                }
            } catch (t: Throwable) {
                status = "Database error: ${t.message}"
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

        scope.launch {
            try {
                val profile = profileDao.getById(profileId) ?: return@launch
                val chat = chatDao.getById(currentChatId) ?: return@launch
                val savedMessages = messageDao.observeForChat(currentChatId).first()

                chatDao.save(chat.copy(profileId = profile.id))
                currentProfileId = profile.id

                val context = getApplication<Application>()
                val modelsDir = context.getExternalFilesDir(null)
                val targetFile = File(modelsDir, activeLoadedModelName)
                val modelPath = if (targetFile.exists()) targetFile.absolutePath else File(modelsDir, MODEL_FILE).absolutePath

                val oldEngine = engine
                oldEngine?.close()
                engineCtx = profile.contextWindowSize
                val newEng = Engine(
                    EngineConfig(
                        modelPath = modelPath,
                        backend = Backend.GPU(),
                        maxNumTokens = profile.contextWindowSize,
                        cacheDir = context.cacheDir.path
                    )
                )
                newEng.initialize()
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
                            thinking = saved.thinking
                        )
                    }
                )
            } catch (t: Throwable) {
                status = "Could not switch profile: ${t.message}"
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
        mtpEnabled: Boolean
    ) {
        val currentProfile = profiles.firstOrNull { it.id == currentProfileId } ?: return
        scope.launch {
            try {
                val updated = currentProfile.copy(
                    temperature = temperature,
                    topK = topK,
                    topP = topP,
                    maxTokens = maxTokens,
                    contextWindowSize = contextWindowSize,
                    thinkingEnabled = thinkingEnabled,
                    mtpEnabled = mtpEnabled
                )
                profileDao.save(updated)

                val context = getApplication<Application>()
                val modelsDir = context.getExternalFilesDir(null)
                val targetFile = File(modelsDir, activeLoadedModelName)
                val modelPath = if (targetFile.exists()) targetFile.absolutePath else File(modelsDir, MODEL_FILE).absolutePath

                val oldEngine = engine
                oldEngine?.close()
                engineCtx = contextWindowSize
                val newEng = Engine(
                    EngineConfig(
                        modelPath = modelPath,
                        backend = Backend.GPU(),
                        maxNumTokens = contextWindowSize,
                        cacheDir = context.cacheDir.path
                    )
                )
                newEng.initialize()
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
        profileThinkingDraft = true
        profileMtpDraft = true
        profileTemperatureDraft = 0.7f
        profileTopKDraft = 40
        profileTopPDraft = 0.95f
        profileMaxTokensDraft = 1024
        profileContextWindowDraft = 4096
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
        profileMtpDraft = profile.mtpEnabled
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
            profileThinkingDraft = true
            profileMtpDraft = true
            profileTemperatureDraft = 0.7f
            profileTopKDraft = 40
            profileTopPDraft = 0.95f
            profileMaxTokensDraft = 1024
            profileContextWindowDraft = 4096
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

                )

                profileDao.save(profile)
                currentProfileId = profile.id
                profileEditorOpen = false
                editingProfileId = null

                val context = getApplication<Application>()
                val modelsDir = context.getExternalFilesDir(null)
                val targetFile = File(modelsDir, activeLoadedModelName)
                val modelPath = if (targetFile.exists()) targetFile.absolutePath else File(modelsDir, MODEL_FILE).absolutePath

                val oldEngine = engine
                oldEngine?.close()
                engineCtx = profileContextWindowDraft
                val newEng = Engine(
                    EngineConfig(
                        modelPath = modelPath,
                        backend = Backend.GPU(),
                        maxNumTokens = profileContextWindowDraft,
                        cacheDir = context.cacheDir.path
                    )
                )
                newEng.initialize()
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

    fun openKb(kbId: String) {
        activeKbId = kbId
        kbEntries = emptyList()
        kbJob?.cancel()
        kbJob = scope.launch {
            kbEntryDao.observeForKb(kbId).collect { kbEntries = it }
        }
    }

    fun saveKbEntry(existingId: String?, topic: String, title: String, content: String, pinned: Boolean) {
        if (title.isBlank() || content.isBlank()) return
        val kbId = activeKbId
        scope.launch {
            try {
                val now = System.currentTimeMillis()
                val existing = existingId?.let { kbEntryDao.getById(it, kbId) }
                kbEntryDao.save(
                    KbEntryEntity(
                        id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                        kbId = kbId,
                        topic = topic.trim().ifBlank { "General" },
                        title = title.trim(),
                        content = content.trim(),
                        pinned = pinned,
                        createdAt = existing?.createdAt ?: now,
                        updatedAt = now
                    )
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
                campaignDao.delete(id)
                if (selectedCampaignId == id) selectedCampaignId = null
            } catch (t: Throwable) {
                status = "Could not delete campaign: ${t.message}"
            }
        }
    }
    private fun reloadEngine(ctxSize: Int): Engine {
        val context = getApplication<Application>()
        val modelsDir = context.getExternalFilesDir(null)
        val targetFile = File(modelsDir, activeLoadedModelName)
        val modelPath = if (targetFile.exists()) targetFile.absolutePath else File(modelsDir, MODEL_FILE).absolutePath
        conversation?.close()
        engine?.close()
        engineCtx = ctxSize
        val newEng = Engine(
            EngineConfig(
                modelPath = modelPath,
                backend = Backend.GPU(),
                maxNumTokens = ctxSize,
                cacheDir = context.cacheDir.path
            )
        )
        newEng.initialize()
        engine = newEng
        return newEng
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

    private suspend fun campaignContextFor(
        campaignId: String,
        playerText: String
    ): Pair<String, List<String>> {
        val entries = kbEntryDao.getAllForKb(campaignKbId(campaignId)).filter { !it.pinned }
        if (entries.isEmpty()) return "" to emptyList()

        val recentText = messages.dropLast(2).takeLast(2).joinToString(" ") { it.text }
        val playerLower = playerText.lowercase()
        val recentLower = recentText.lowercase()
        val playerWords = noteWords(playerText)
        val recentWords = noteWords(recentText) - playerWords

        val top = entries.map { e ->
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
            .take(3)
            .map { it.first }

        if (top.isEmpty()) return "" to emptyList()

        val header = "[Campaign reference notes for this turn, not spoken by the user. " +
                "Use these names and facts exactly. Notes marked DM Only are secrets: use them to steer the story " +
                "with hints and behavior, and never state them outright unless you are assisting the DM.]\n"
        val body = top.joinToString("\n\n") { "## ${it.title} [${it.topic}]\n${it.content.take(900)}" }
        val labels = top.map {
            if (it.topic.startsWith("DM Only", ignoreCase = true)) "a DM-only note" else it.title
        }
        return (header + body) to labels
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
                val savedMessages = messageDao.observeForChat(chatId).first()

                currentChatId = chat.id
                currentProfileId = chat.profileId ?: "general"
                currentCampaignId = chat.campaignId
                messages.clear()

                val e: Engine
                if (chat.campaignId != null) {
                    e = reloadEngine(DndConfig.CONTEXT_WINDOW)
                } else {
                    conversation?.close()
                    e = engine ?: return@launch
                }
                conversation = newConversation(e, savedMessages)

                messages.addAll(
                    savedMessages.map { saved ->
                        ChatMessage(
                            fromUser = saved.fromUser,
                            text = saved.text,
                            stats = saved.stats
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

    override fun onCleared() {
        scope.cancel()
        conversation?.close()
        engine?.close()
    }
}

class MainActivity : ComponentActivity() {
    private val vm: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CampfireTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    CampfireApp(vm)
                }
            }
        }
    }
}

@Composable
fun CampfireApp(vm: ChatViewModel) {
    var currentScreen by rememberSaveable { mutableStateOf(AppScreen.HOME) }

    when (currentScreen) {
        AppScreen.HOME -> HomeScreen(
            vm = vm,
            onNavigateToScreen = { currentScreen = it }
        )
        AppScreen.CHAT -> ActiveChatScreen(
            vm = vm,
            onNavigateHome = {
                currentScreen = if (vm.currentCampaignId != null) AppScreen.DND_CAMPAIGN else AppScreen.HOME
            },
            onNavigateToRecent = {
                currentScreen = if (vm.currentCampaignId != null) AppScreen.DND_CAMPAIGN else AppScreen.RECENT_CHATS
            }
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
            onNavigateHome = { currentScreen = AppScreen.HOME }
        )
        AppScreen.LOCAL_DREAM -> LocalDreamScreen(
            onNavigateHome = { currentScreen = AppScreen.HOME }
        )
        AppScreen.KB_BROWSER -> KbScreen(
            vm = vm,
            title = if (vm.activeKbId == GENERAL_KB_ID) "Knowledge Base" else "Campaign Notes",
            onNavigateHome = {
                currentScreen = if (vm.activeKbId == GENERAL_KB_ID) AppScreen.HOME else AppScreen.DND_CAMPAIGN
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
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surface,
                drawerShape = RoundedCornerShape(0.dp)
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
                    label = { Text("D&D") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onNavigateToScreen(AppScreen.DND_LIST)
                    },
                    shape = RoundedCornerShape(0.dp)
                )
                NavigationDrawerItem(
                    label = { Text("D&D Builder") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onNavigateToScreen(AppScreen.DND_BUILDER)
                    },
                    shape = RoundedCornerShape(0.dp)
                )
                NavigationDrawerItem(
                    label = { Text("D&D Building Status") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onNavigateToScreen(AppScreen.DND_BUILDING)
                    },
                    shape = RoundedCornerShape(0.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Knowledge Base") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        vm.openKb(GENERAL_KB_ID)
                        onNavigateToScreen(AppScreen.KB_BROWSER)
                    },
                    shape = RoundedCornerShape(0.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Kiwix Library") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onNavigateToScreen(AppScreen.KIWIX_LIBRARY)
                    },
                    shape = RoundedCornerShape(0.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Manage AI Profiles") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onNavigateToScreen(AppScreen.CREATE_PROFILE)
                    },
                    shape = RoundedCornerShape(0.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Local Dream") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onNavigateToScreen(AppScreen.LOCAL_DREAM)
                    },
                    shape = RoundedCornerShape(0.dp)
                )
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
                        // Ready status pill in top right
                        Surface(
                            shape = RoundedCornerShape(0.dp),
                            color = if (vm.ready) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.padding(end = 12.dp),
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
                                    if (vm.ready) "Ready" else vm.status.take(15),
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
                        text = "NEW CHAT",
                        onClick = {
                            if (vm.ready && !vm.busy) {
                                vm.newChat()
                                onNavigateToScreen(AppScreen.CHAT)
                            }
                        }
                    )

                    HomeBigButton(
                        text = "MODEL MANAGER",
                        onClick = {
                            onNavigateToScreen(AppScreen.MODEL_MANAGER)
                        }
                    )

                    HomeBigButton(
                        text = "RECENT CHATS",
                        onClick = {
                            onNavigateToScreen(AppScreen.RECENT_CHATS)
                        }
                    )
                }
            }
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
    var selectedTab by remember { mutableStateOf(0) } // 0: Text Generation, 1: Image Generation
    var showCustomUrlDialog by remember { mutableStateOf(false) }
    var customModelUrl by remember { mutableStateOf("") }
    var customFileName by remember { mutableStateOf("") }
    var customHfToken by remember { mutableStateOf("") }
    var downloadingTargetFile by remember { mutableStateOf<String?>(null) }

    val textPresets = remember {
        listOf(
            PresetModelInfo(
                name = "Qwen 3 0.6B-it (Small)",
                description = "Ultra-fast, lightweight 0.6B model designed for small memory devices and fast response.",
                fileName = "Qwen3-0.6B-Instruct.litertlm",
                downloadUrl = "https://huggingface.co/emmkei/Qwen3-0.6B.litertlm/resolve/main/Qwen3-0.6B.litertlm",
                sizeText = "~614 MB"
            ),
            PresetModelInfo(
                name = "Gemma 4 E2B-it (Medium)",
                description = "Balanced 2B parameter instruct model optimized for local mobile execution.",
                fileName = "gemma-4-E2B-it.litertlm",
                downloadUrl = "https://huggingface.co/Manoj-1Kumar/gemma-4-E2B-it-litertlm/resolve/main/gemma-4-E2B-it.litertlm",
                sizeText = "~2.5 GB"
            ),
            PresetModelInfo(
                name = "Gemma 4 E4B-it (Large)",
                description = "Higher capacity 4B parameter instruct model for expanded capability and reasoning.",
                fileName = "gemma-4-E4B-it.litertlm",
                downloadUrl = "https://huggingface.co/chjian007/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm",
                sizeText = "~3.6 GB"
            )
        )
    }

    val imagePresets = remember {
        listOf(
            PresetModelInfo(
                name = "Realistic Vision V5.1 (Small)",
                description = "Optimized SD 1.5 checkpoint for high quality photorealistic image generation.",
                fileName = "realistic-vision-v5.1-small.safetensors",
                downloadUrl = "https://huggingface.co/SG161222/Realistic_Vision_V5.1_noVAE/resolve/main/Realistic_Vision_V5.1_fp16-no-ema.safetensors",
                sizeText = "~2.1 GB"
            ),
            PresetModelInfo(
                name = "Realistic Vision V5.1 Full (Large)",
                description = "Full precision photorealistic SD 1.5 checkpoint for maximum fidelity.",
                fileName = "realistic-vision-v5.1-large.safetensors",
                downloadUrl = "https://huggingface.co/SG161222/Realistic_Vision_V5.1_noVAE/resolve/main/Realistic_Vision_V5.1.safetensors",
                sizeText = "~4.2 GB"
            )
        )
    }

    if (showCustomUrlDialog) {
        AlertDialog(
            onDismissRequest = { showCustomUrlDialog = false },
            title = { Text("Download Custom Build / URL", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Enter a direct download link for custom or experimental models (.litertlm, .safetensors, .tflite).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = customModelUrl,
                        onValueChange = { customModelUrl = it },
                        label = { Text("Model Download URL") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                        shape = RoundedCornerShape(0.dp)
                    )
                    OutlinedTextField(
                        value = customFileName,
                        onValueChange = { customFileName = it },
                        label = { Text("File Name on Device") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(0.dp)
                    )
                    OutlinedTextField(
                        value = customHfToken,
                        onValueChange = { customHfToken = it },
                        label = { Text("Hugging Face Token (optional)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(0.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (customModelUrl.isNotBlank() && customFileName.isNotBlank()) {
                            downloadingTargetFile = customFileName
                            vm.downloadModel(
                                customModelUrl.trim(),
                                customFileName.trim(),
                                customHfToken.trim().ifBlank { null }
                            )
                            showCustomUrlDialog = false
                        }
                    },
                    enabled = customModelUrl.isNotBlank() && customFileName.isNotBlank() && !vm.downloadingModel,
                    shape = RoundedCornerShape(0.dp)
                ) { Text("Download") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomUrlDialog = false }) { Text("Cancel") }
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
                }
            )
        },
        floatingActionButton = {
            SmallFloatingActionButton(
                onClick = { showCustomUrlDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(0.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Custom URL Download")
            }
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
            // Tabs for Text Generation vs Image Generation
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Text Generation", fontWeight = FontWeight.Bold) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Image Generation", fontWeight = FontWeight.Bold) }
                )
            }

            // Global download status if active
            if (vm.downloadingModel) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(0.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Download,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Downloading Model...",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        LinearProgressIndicator(
                            progress = { vm.downloadProgress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            vm.downloadStatus,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (vm.downloadStatus.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        vm.downloadStatus,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            val currentPresets = if (selectedTab == 0) textPresets else imagePresets
            Text(
                if (selectedTab == 0) "Text Generation Presets (LiteRT LLMs)" else "Image Generation Presets (SD 1.5 / SDXL)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            currentPresets.forEach { preset ->
                val installedFile = vm.installedModels.firstOrNull { it.name.equals(preset.fileName, ignoreCase = true) }
                val isInstalled = installedFile != null
                val isLoaded = isInstalled && installedFile.name == vm.activeLoadedModelName

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isLoaded) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f) else MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(1.dp, if (isLoaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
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
                                Text(
                                    preset.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "${preset.sizeText} • ${preset.fileName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }

                            if (isLoaded) {
                                Surface(
                                    shape = RoundedCornerShape(0.dp),
                                    color = MaterialTheme.colorScheme.primary
                                ) {
                                    Text(
                                        "Active",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                            } else if (isInstalled) {
                                Surface(
                                    shape = RoundedCornerShape(0.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        "Installed",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }

                        Text(
                            preset.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isInstalled && !isLoaded && selectedTab == 0) {
                                Button(
                                    onClick = { vm.loadModel(installedFile) },
                                    enabled = vm.ready && !vm.busy,
                                    shape = RoundedCornerShape(0.dp)
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Load Model")
                                }
                            } else if (!isInstalled) {
                                Button(
                                    onClick = {
                                        downloadingTargetFile = preset.fileName
                                        vm.downloadModel(preset.downloadUrl, preset.fileName)
                                    },
                                    enabled = !vm.downloadingModel,
                                    shape = RoundedCornerShape(0.dp)
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Download")
                                }
                            }
                        }
                    }
                }
            }

            // INSTALLED MODELS ON DEVICE SECTION
            Text(
                "Installed Models on Device",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            if (vm.installedModels.isEmpty()) {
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
                            "No model files found in app storage.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            } else {
                vm.installedModels.forEach { file ->
                    val isLoaded = file.name == vm.activeLoadedModelName
                    val fileSizeMb = file.length() / (1024 * 1024)

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isLoaded) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f) else MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(1.dp, if (isLoaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        file.name,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isLoaded) {
                                        Spacer(Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(0.dp),
                                            color = MaterialTheme.colorScheme.primary
                                        ) {
                                            Text(
                                                "Loaded",
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                color = MaterialTheme.colorScheme.onPrimary
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Size: $fileSizeMb MB • Path: ${file.absolutePath}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }

                            if (!isLoaded && file.name.endsWith(".litertlm")) {
                                IconButton(
                                    onClick = { vm.loadModel(file) },
                                    enabled = vm.ready && !vm.busy
                                ) {
                                    Icon(
                                        Icons.Default.PlayArrow,
                                        contentDescription = "Load Model",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            IconButton(
                                onClick = { vm.deleteModelFile(file) },
                                enabled = !vm.busy
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete Model",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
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
    var profileIdea by remember { mutableStateOf("") }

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

                        // KIWIX SETTINGS
                        Text(
                            "Kiwix Offline Knowledge",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )

                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Enable Kiwix Search", modifier = Modifier.weight(1f))
                            Switch(
                                checked = vm.profileKiwixEnabledDraft,
                                onCheckedChange = { vm.setProfileKiwixEnabled(it) }
                            )
                        }

                        if (vm.profileKiwixEnabledDraft) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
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

                                    val availableCategories = listOf("Shop", "Medical", "General")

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
                                                        currentCategories.joinToString(
                                                            ", "
                                                        )
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }
                            }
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
    onNavigateHome: () -> Unit,
    onNavigateToRecent: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var profileMenuExpanded by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val selectedProfile = vm.profiles.firstOrNull { it.id == vm.currentProfileId }

    // Dialog state for active parameters including MTP and Thinking
    var activeCtx by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.contextWindowSize ?: 4096) }
    var activeTemp by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.temperature ?: 0.7f) }
    var activeTopK by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.topK ?: 40) }
    var activeTopP by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.topP ?: 0.95f) }
    var activeMaxTokens by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.maxTokens ?: 1024) }
    var activeThinking by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.thinkingEnabled ?: true) }
    var activeMtp by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.mtpEnabled ?: true) }

    LaunchedEffect(vm.messages.size, vm.messages.lastOrNull()?.text, vm.messages.lastOrNull()?.thinking) {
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
                            activeMtp
                        )
                    }
                ) {
                    Text("Apply & Restart")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSettingsDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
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
                                    text = { Text(profile.name) },
                                    onClick = {
                                        profileMenuExpanded = false
                                        vm.switchProfile(profile.id)
                                    }
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Home")
                    }
                },
                actions = {
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Parameters")
                    }
                    IconButton(onClick = onNavigateToRecent) {
                        Icon(Icons.Default.History, contentDescription = "History")
                    }
                    IconButton(
                        onClick = { vm.newChat(inCampaign = vm.currentCampaignId != null) },
                        enabled = vm.ready && !vm.busy
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "New Chat")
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
            // Status bar
            if (!vm.ready || vm.busy) {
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

            // Message List
            LazyColumn(
                modifier = Modifier.weight(1f),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(vm.messages) { m ->
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart
                    ) {
                        SelectionContainer {
                            Surface(
                                modifier = Modifier.widthIn(max = 320.dp),
                                shape = RoundedCornerShape(0.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                                color = if (m.fromUser) {
                                    MaterialTheme.colorScheme.surfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.surface
                                }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = if (m.text.isEmpty() && !m.fromUser) "..." else m.text,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    if (m.stats.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            m.stats,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.outline
                                        )
                                    }
                                }
                                if (!m.fromUser && m.thinking.isNotBlank()) {
                                    ThinkingBlock(m.thinking, streaming = vm.busy && m.text.isEmpty())
                                    Spacer(Modifier.height(8.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Input Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    enabled = vm.ready && !vm.busy,
                    placeholder = { Text("Type a message...") },
                    shape = RoundedCornerShape(24.dp)
                )

                Spacer(Modifier.width(8.dp))

                FloatingActionButton(
                    onClick = {
                        if (input.isNotBlank()) {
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
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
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
                        modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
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
    onDismiss: () -> Unit,
    onSave: (topic: String, title: String, content: String, pinned: Boolean) -> Unit
) {
    var topic by remember { mutableStateOf(entry?.topic ?: "") }
    var title by remember { mutableStateOf(entry?.title ?: "") }
    var content by remember { mutableStateOf(entry?.content ?: "") }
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
                    subtitle = "Gemma is the DM and you play",
                    icon = Icons.Default.PlayArrow,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    onClick = {
                        if (vm.ready && !vm.busy) {
                            vm.startCampaignSession(campaign.id, DM_PROFILE_ID)
                            onStartSession()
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
                if (vm.campaignChats.isNotEmpty()) {
                    Text(
                        "Sessions",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    vm.campaignChats.forEach { chat ->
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
    var name by remember { mutableStateOf(campaign?.name ?: "") }
    var premise by remember { mutableStateOf(campaign?.premise ?: "") }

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
    var name by remember { mutableStateOf("") }
    var idea by remember { mutableStateOf("") }
    var genres by remember { mutableStateOf(setOf<String>()) }
    var length by remember { mutableStateOf("Short arc") }
    var ownCharacter by remember { mutableStateOf(false) }
    var charName by remember { mutableStateOf("") }
    var charRace by remember { mutableStateOf("") }
    var charClass by remember { mutableStateOf("") }
    var charHp by remember { mutableStateOf("") }
    var charNotes by remember { mutableStateOf("") }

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
                    Button(
                        onClick = {
                            vm.startBuiltCampaign(id)
                            onStartPlaying()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Start playing") }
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
