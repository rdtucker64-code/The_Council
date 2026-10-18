package com.dmgallery.campfire

import android.app.Application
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.font.FontFamily
import com.google.ai.edge.litertlm.tool

const val MODEL_FILE = "gemma-4-E2B-it.litertlm"
const val KB_TEST_ENABLED = true
const val GENERAL_KB_ID = "general"
const val SYSTEM_PROMPT = "You are Campfire, a helpful AI assistant. Use the offline Kiwix library reference knowledge provided in the chat context to answer questions accurately and comprehensively. Be helpful, friendly, and keep answers concise."

enum class AppScreen {
    HOME,
    CHAT,
    CREATE_PROFILE,
    RECENT_CHATS,
    MODEL_MANAGER,
    KIWIX_LIBRARY,
    KB_BROWSER
}

data class ChatMessage(val fromUser: Boolean, val text: String, val stats: String = "")

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val database = DatabaseProvider.get(app)
    private val profileDao = database.profileDao()
    private val chatDao = database.chatDao()
    private val messageDao = database.messageDao()
    private val kbEntryDao = database.kbEntryDao()
    var profiles by mutableStateOf<List<ProfileEntity>>(emptyList())
        private set
    var kbEntries by mutableStateOf<List<KbEntryEntity>>(emptyList())
        private set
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



    init {
        refreshInstalledModels()

        // Observe saved chats
        scope.launch {
            chatDao.observeAll().collect { savedChats ->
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
            kbEntryDao.observeForKb(GENERAL_KB_ID).collect { kbEntries = it }
        }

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
                            contextWindowSize = generalProfile?.contextWindowSize ?: 4096,
                            thinkingEnabled = generalProfile?.thinkingEnabled ?: true,
                            mtpEnabled = generalProfile?.mtpEnabled ?: true,
                            kiwixEnabled = generalProfile?.kiwixEnabled ?: false,
                            kiwixCategories = generalProfile?.kiwixCategories ?: ""
                        )
                    )
                }
            } catch (t: Throwable) {
                status = "Profile database error: ${t.message}"
                return@launch
            }
            try {
                val now = System.currentTimeMillis()
                chatDao.save(
                    ChatEntity(
                        id = currentChatId,
                        title = "New chat",
                        profileId = null,
                        createdAt = now,
                        updatedAt = now
                    )
                )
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

    fun refreshInstalledModels() {
        val context = getApplication<Application>()
        val dir = context.getExternalFilesDir(null)
        installedModels = dir?.listFiles { file ->
            file.isFile && (file.name.endsWith(".litertlm") || file.name.endsWith(".bin") || file.name.endsWith(".tflite"))
        }?.toList() ?: emptyList()
    }

    fun downloadModel(urlStr: String, fileName: String) {
        if (downloadingModel || urlStr.isBlank() || fileName.isBlank()) return
        downloadingModel = true
        downloadProgress = 0f
        downloadStatus = "Connecting..."

        scope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val targetFile = File(context.getExternalFilesDir(null), fileName)
                val url = URL(urlStr)
                val connection = url.openConnection() as HttpURLConnection
                connection.connect()
                val totalSize = connection.contentLength
                val inputStream = connection.inputStream
                val outputStream = targetFile.outputStream()

                val buffer = ByteArray(8192)
                var bytesRead: Int
                var downloadedBytes = 0L

                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    outputStream.write(buffer, 0, bytesRead)
                    downloadedBytes += bytesRead
                    if (totalSize > 0) {
                        downloadProgress = downloadedBytes.toFloat() / totalSize
                        downloadStatus = "Downloading... ${(downloadProgress * 100).toInt()}%"
                    } else {
                        downloadStatus = "Downloading... ${downloadedBytes / (1024 * 1024)} MB"
                    }
                }
                outputStream.close()
                inputStream.close()

                downloadStatus = "Download complete!"
                refreshInstalledModels()
            } catch (t: Throwable) {
                downloadStatus = "Failed: ${t.message}"
            } finally {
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
                conversation = newConversation(e)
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
    private fun newConversation(
        e: Engine,
        history: List<MessageEntity> = emptyList(),
        profileId: String = currentProfileId
    ): Conversation {
        val selectedProfile = profiles.firstOrNull { it.id == profileId }
        var prompt = selectedProfile?.systemPrompt ?: SYSTEM_PROMPT
        val kiwixEnabled = selectedProfile?.kiwixEnabled == true
        android.util.Log.d("KiwixTool", "newConversation: profile=${selectedProfile?.name} kiwixEnabled=$kiwixEnabled historySize=${history.size}")
        val allowedCategories = selectedProfile?.kiwixCategories.orEmpty()
            .split(",").map { it.trim() }.filter { it.isNotBlank() }


        if (kiwixEnabled) {
            prompt += "\n\nYou have two tools for an offline reference library. " +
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
        if (KB_TEST_ENABLED) {
            prompt += "\n\nYou also have the user's saved notes, with two tools: kbSearch and kbRead. " +
                    "When the user asks about their own projects, setup, preferences, or something they told you before, " +
                    "call kbSearch first with 1 to 4 keywords, then call kbRead on the best match if you need the full note. " +
                    "Answer from the notes, and say so if the notes do not cover it. " +
                    "Do not use the notes for general knowledge questions."
        }

        val thinkingEnabled = selectedProfile?.thinkingEnabled ?: true
        val mtpEnabled = selectedProfile?.mtpEnabled ?: true
        val temperature = selectedProfile?.temperature ?: 0.7f
        val topK = selectedProfile?.topK ?: 40
        val topP = selectedProfile?.topP ?: 0.95f
        val maxTokens = selectedProfile?.maxTokens ?: 1024

        return e.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(prompt),
                initialMessages = history.map { saved ->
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
                    if (KB_TEST_ENABLED) {
                        add(
                            tool(
                                KbTools(
                                    kbId = "general",
                                    dao = kbEntryDao,
                                    onSources = { q, titles ->
                                        synchronized(kiwixSources) {
                                            kiwixSources.add(
                                                if (q == "read") "Read note: ${titles.joinToString("; ")}"
                                                else "Notes search \"$q\": " +
                                                        if (titles.isEmpty()) "no notes found" else titles.joinToString("; ")
                                            )
                                        }
                                    }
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
                        createdAt = System.currentTimeMillis()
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
                        updatedAt = System.currentTimeMillis()
                    )
                )

                // Retrieve active profile to check Kiwix settings
                val activeProfile = currentProfileId?.let { profileDao.getById(it) }

                var finalPrompt = text

                var reply = ""
                try {
                    val t0 = System.currentTimeMillis()
                    var first = -1L

                    synchronized(kiwixSources) { kiwixSources.clear() }
                    conv.sendMessageAsync(finalPrompt).collect { chunk ->
                        if (first < 0) first = System.currentTimeMillis() - t0
                        reply += chunk.toString()
                        messages[replyIdx] = messages[replyIdx].copy(text = reply)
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
                            createdAt = now + 1
                        )
                    )
// Rebuild the conversation from the clean saved messages so
// article text from the Kiwix tool is dropped before the next question
                    val e = engine
                    if (e != null && chatId == currentChatId) {
                        val cleanHistory = messageDao.observeForChat(chatId).first()
                        conversation?.close()
                        conversation = newConversation(e, cleanHistory)
                    }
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
                            createdAt = now + 1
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

    fun newChat() {
        val e = engine ?: return
        if (busy) return

        scope.launch {
            val now = System.currentTimeMillis()
            val newId = java.util.UUID.randomUUID().toString()

            try {
                chatDao.save(
                    ChatEntity(
                        id = newId,
                        title = "New chat",
                        profileId = currentProfileId,
                        createdAt = now,
                        updatedAt = now
                    )
                )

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
                            stats = saved.stats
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

    fun saveKbEntry(existingId: String?, topic: String, title: String, content: String, pinned: Boolean) {
        if (title.isBlank() || content.isBlank()) return
        scope.launch {
            try {
                val now = System.currentTimeMillis()
                val existing = existingId?.let { kbEntryDao.getById(it, GENERAL_KB_ID) }
                kbEntryDao.save(
                    KbEntryEntity(
                        id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                        kbId = GENERAL_KB_ID,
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
        scope.launch {
            try {
                kbEntryDao.delete(id, GENERAL_KB_ID)
            } catch (t: Throwable) {
                status = "Could not delete note: ${t.message}"
            }
        }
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
            try {
                val chat = chatDao.getById(chatId) ?: return@launch
                val savedMessages = messageDao.observeForChat(chatId).first()

                currentChatId = chat.id
                currentProfileId = chat.profileId ?: "general"
                conversation?.close()

                val e = engine ?: return@launch
                conversation = newConversation(e, savedMessages)

                messages.clear()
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
                    val now = System.currentTimeMillis()
                    val newId = java.util.UUID.randomUUID().toString()

                    chatDao.save(
                        ChatEntity(
                            id = newId,
                            title = "New chat",
                            profileId = currentProfileId,
                            createdAt = now,
                            updatedAt = now
                        )
                    )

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
            MaterialTheme {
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
            onNavigateHome = { currentScreen = AppScreen.HOME },
            onNavigateToRecent = { currentScreen = AppScreen.RECENT_CHATS }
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
        AppScreen.KB_BROWSER -> KbScreen(
            vm = vm,
            onNavigateHome = { currentScreen = AppScreen.HOME }
        )

    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vm: ChatViewModel,
    onNavigateToScreen: (AppScreen) -> Unit
) {
    val selectedProfile = vm.profiles.firstOrNull { it.id == vm.currentProfileId }
    var profileMenuExpanded by remember { mutableStateOf(false) }
    var kiwixResult by remember { mutableStateOf("") }
    var kiwixLoading by remember { mutableStateOf(false) }
    val kiwixScope = rememberCoroutineScope()


    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            modifier = Modifier.size(36.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("🔥", fontSize = 18.sp)
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Campfire", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                            Text("On-Device AI Assistant", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                },
                actions = {
                    // Model status pill
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (vm.ready) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Welcome Card with Persona Selection
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        "Welcome to Campfire",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Run powerful local AI directly on your device without cloud connection.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(Modifier.height(14.dp))

                    // Active Profile Selector Pill
                    Box {
                        OutlinedButton(
                            onClick = { profileMenuExpanded = true },
                            enabled = vm.ready && !vm.busy,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                Icons.Default.Person,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Active Profile: ${selectedProfile?.name ?: "Loading..."}")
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
                }
            }

            Text(
                "Quick Actions",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )

            // 1. START NEW CHAT BUTTON
            ActionCard(
                title = "Start New Chat",
                subtitle = "Launch a clean conversation session",
                icon = Icons.Default.Add,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                onClick = {
                    if (vm.ready && !vm.busy) {
                        vm.newChat()
                        onNavigateToScreen(AppScreen.CHAT)
                    }
                }
            )

            // 2. MODEL MANAGER BUTTON
            ActionCard(
                title = "Model Manager",
                subtitle = "Download, install, and switch LiteRT models",
                icon = Icons.Default.Storage,
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                onClick = {
                    onNavigateToScreen(AppScreen.MODEL_MANAGER)
                }
            )

            // 3. MANAGE AI PROFILES BUTTON
            ActionCard(
                title = "Manage AI Profiles",
                subtitle = "Create, edit, and delete personas & parameters",
                icon = Icons.Default.AutoAwesome,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                onClick = {
                    onNavigateToScreen(AppScreen.CREATE_PROFILE)
                }
            )

            // 4. OPEN RECENT CHAT FROM LOGS BUTTON
            ActionCard(
                title = "Recent Chat Logs",
                subtitle = "Browse saved conversation transcripts and history",
                icon = Icons.Default.History,
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = {
                    onNavigateToScreen(AppScreen.RECENT_CHATS)
                }
            )

            // 5. KIWIX LIBRARY MANAGER BUTTON
            ActionCard(
                title = "Kiwix Library Manager",
                subtitle = "Manage & categorize offline zim books (127.0.0.1:8888)",
                icon = Icons.Default.Book,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                onClick = {
                    onNavigateToScreen(AppScreen.KIWIX_LIBRARY)
                }
            )
            ActionCard(
                title = "Knowledge Base",
                subtitle = "Notes Campfire keeps about you and your projects",
                icon = Icons.Default.Psychology,
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                onClick = {
                    onNavigateToScreen(AppScreen.KB_BROWSER)
                }
            )


            Spacer(Modifier.height(8.dp))

            // RECENT CONVERSATIONS PREVIEW
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Recent Conversations",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                TextButton(
                    onClick = { onNavigateToScreen(AppScreen.RECENT_CHATS) }
                ) {
                    Text("View All")
                }
            }

            if (vm.chats.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "No saved chats yet. Start a new chat above!",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            } else {
                vm.chats.take(4).forEach { chat ->
                    RecentChatRowItem(
                        chat = chat,
                        onClick = {
                            if (vm.ready && !vm.busy) {
                                vm.openChat(chat.id)
                                onNavigateToScreen(AppScreen.CHAT)
                            }
                        },
                        onDelete = { vm.deleteChat(chat.id) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelManagerScreen(
    vm: ChatViewModel,
    onNavigateHome: () -> Unit
) {
    var modelUrl by remember { mutableStateOf("https://huggingface.co/lite-rt/gemma-4-E2B-it-litertlm/resolve/main/gemma-4-E2B-it.litertlm") }
    var fileName by remember { mutableStateOf("gemma-4-E2B-it.litertlm") }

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
            // DOWNLOAD SECTION
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Download Model from URL / Hugging Face",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    OutlinedTextField(
                        value = modelUrl,
                        onValueChange = { modelUrl = it },
                        label = { Text("Model Direct Download URL (.litertlm)") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3
                    )

                    OutlinedTextField(
                        value = fileName,
                        onValueChange = { fileName = it },
                        label = { Text("File Name on Device") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (vm.downloadingModel) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(
                                progress = { vm.downloadProgress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(vm.downloadStatus, style = MaterialTheme.typography.labelSmall)
                        }
                    } else {
                        Button(
                            onClick = { vm.downloadModel(modelUrl, fileName) },
                            enabled = modelUrl.isNotBlank() && fileName.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Download & Install Model")
                        }
                        if (vm.downloadStatus.isNotBlank()) {
                            Text(
                                vm.downloadStatus,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (vm.downloadStatus.startsWith("Failed")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            Text(
                "Installed Models on Device",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            if (vm.installedModels.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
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
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isLoaded) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                        )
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
                                            shape = RoundedCornerShape(6.dp),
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

                            if (!isLoaded) {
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
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor
        )
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = CircleShape,
                color = contentColor.copy(alpha = 0.15f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        icon,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = contentColor
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.8f)
                )
            }
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = contentColor.copy(alpha = 0.6f)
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
        shape = RoundedCornerShape(14.dp)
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

    LaunchedEffect(vm.messages.size, vm.messages.lastOrNull()?.text) {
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
                        onClick = { vm.newChat() },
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
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = if (vm.busy) "Thinking..." else vm.status,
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
                        Surface(
                            modifier = Modifier.widthIn(max = 320.dp),
                            shape = RoundedCornerShape(
                                topStart = 16.dp,
                                topEnd = 16.dp,
                                bottomStart = if (m.fromUser) 16.dp else 4.dp,
                                bottomEnd = if (m.fromUser) 4.dp else 16.dp
                            ),
                            color = if (m.fromUser) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                SelectionContainer {
                                    Text(
                                        text = if (m.text.isEmpty() && !m.fromUser) "..." else m.text,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                if (m.stats.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    SelectionContainer {
                                        Text(
                                            m.stats,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.outline
                                        )
                                    }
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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KbScreen(
    vm: ChatViewModel,
    onNavigateHome: () -> Unit
) {
    var editing by remember { mutableStateOf<KbEntryEntity?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<KbEntryEntity?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Knowledge Base", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
                                        entry.content,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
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