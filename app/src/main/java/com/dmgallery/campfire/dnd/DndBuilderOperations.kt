package com.dmgallery.campfire

import android.app.Application
import android.content.Intent
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

suspend fun ChatViewModel.loadBuildReviewState(campaignId: String) {
    val c = campaignDao.getById(campaignId) ?: return
    CampaignAliasResolver.loadFromCampaign(c)
    buildReviewKnobs = CampaignAliasResolver.getActiveKnobs()
    val skin = CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
    buildActiveSkin = skin
    buildReviewSkinText = skin.toLabeledLines()
    val stateObj = runCatching { JSONObject(c.buildState.ifBlank { "{}" }) }.getOrDefault(JSONObject())
    buildActivePlan = BuildPlan.fromJson(stateObj.optJSONObject("plan"))
    val canonFromCol = c.canonJson.takeIf { it.isNotBlank() }?.let { runCatching { CampaignCanon.fromJson(JSONObject(it)) }.getOrNull() }
    buildActiveCanon = canonFromCol?.takeIf { it.hasContent() } ?: CampaignCanon.fromJson(stateObj.optJSONObject("canon"))
    val stagedArr = stateObj.optJSONArray("stagedNotes")
    val stagedFactions = mutableListOf<String>()
    val stagedReligions = mutableListOf<String>()
    if (stagedArr != null) {
        for (i in 0 until stagedArr.length()) {
            val o = stagedArr.optJSONObject(i) ?: continue
            val topic = o.optString("topic")
            val title = o.optString("title").trim()
            if (title.isNotBlank()) {
                if (topic.equals("Factions", ignoreCase = true)) stagedFactions.add(title)
                if (topic.equals("Religions", ignoreCase = true)) stagedReligions.add(title)
            }
        }
    }
    val roomFactions = storyRepository.getFactions(campaignId).map { it.name }.filter { it.isNotBlank() }
    buildActiveFactions = (roomFactions + stagedFactions).distinct()
    buildActiveReligions = stagedReligions.distinct()
    buildAwaitingCharacter = c.awaitingCharacterCreation()
}

fun stepsFromState(state: String): List<BuildStep> {
    val done = HashSet<String>()
    val skipped = HashSet<String>()
    try {
        val root = JSONObject(state.ifBlank { "{}" })
        root.optJSONArray("done")?.let {
            for (i in 0 until it.length()) done.add(it.getString(i))
        }
        root.optJSONArray("skipped")?.let {
            for (i in 0 until it.length()) skipped.add(it.getString(i))
        }
    } catch (t: Throwable) { }
    return ROUNDS.map {
        val st = when {
            it.id in skipped -> 4
            it.id in done -> 2
            else -> 0
        }
        BuildStep(it.id, it.label, st)
    }
}

suspend fun ChatViewModel.builderCall(e: Engine, system: String, input: String, s: GenSettings): String {
    var out = ""
    buildLive = ""
    LlmEngineQueue.runExclusive {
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
            c.sendMessageStream(input).collect { chunk ->
                out += chunk.toString()
                buildLive = BeatTextCleaner.sanitizeBuilderStreamPreview(out)
            }
        }
    }
    android.util.Log.d("Builder", "round output: ${out.take(600)}")
    return out.trim()
}

suspend fun ChatViewModel.runBuild(id: String) {
    val context = getApplication<Application>()
    CampaignBuildService.onTimeoutCallback = {
        buildJob?.cancel(CancellationException("Android background time limit reached. Progress is saved — tap Resume to continue."))
    }
    try {
        buildPausedForScreenOff = false
        conversation?.close()
        conversation = null
        val e = LlmEngineQueue.runExclusive {
            ensureEngine(vision = LlmEngineManager.VisionRequirement.TEXT_ONLY)
        }
        val builder = CampaignBuilder(
            campaignDao = campaignDao,
            storyRepository = storyRepository,
            call = { system, input, s -> builderCall(e, system, input, s) },
            onStep = { stepId, st ->
                buildSteps = buildSteps.map { if (it.id == stepId) it.copy(state = st) else it }
                if (st == 1) {
                    val label = buildSteps.firstOrNull { it.id == stepId }?.label ?: stepId
                    val doneCount = buildSteps.count { it.state == 2 || it.state == 4 }
                    CampaignBuildService.updateNotification(context, "Step ${doneCount + 1}/${buildSteps.size}: $label...")
                }
            }
        )
        builder.run(id)
        loadBuildReviewState(id)
        val camp = campaignDao.getById(id)
        buildResumability = camp?.let { CampaignBuilder.assessResumability(it) } ?: CampaignBuilder.BuildResumability.Complete
        buildFinished = camp != null && !camp.buildIncomplete() && !buildAwaitingCharacter
    } catch (c: CancellationException) {
        buildError = c.message?.takeIf { it.isNotBlank() } ?: "Stopped. Your progress is saved. Tap Resume to continue."
        campaignDao.getById(id)?.let { buildResumability = CampaignBuilder.assessResumability(it) }
    } catch (t: Throwable) {
        val pm = context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
        val screenOff = pm != null && !pm.isInteractive
        if (screenOff) {
            buildPausedForScreenOff = true
            buildError = "Paused while the screen was off (GPU/CPU suspended). Completed steps are saved — tap Resume to continue."
        } else {
            buildError = t.message ?: t::class.simpleName
        }
        campaignDao.getById(id)?.let { buildResumability = CampaignBuilder.assessResumability(it) }
    } finally {
        CampaignBuildService.onTimeoutCallback = null
        CampaignBuildService.releaseWakeLockSafely()
        stopBuildService()
        engine?.let { eng ->
            try { conversation = newConversation(eng) } catch (t: Throwable) { }
        }
        buildRunning = false
        busy = false
        buildLive = ""
    }
}

fun ChatViewModel.submitCustomCharacterAndStart(
    campaignId: String,
    charName: String,
    charLevel: Int,
    charRace: String,
    charClass: String,
    charBackground: String,
    charFeats: List<String>,
    charNotes: String,
    charFaction: String = "",
    charFaith: String = "",
    onReadyToPlay: () -> Unit
) {
    if (!ready || busy || buildRunning) return
    startBuildService()
    buildCampaignId = campaignId
    buildError = null
    buildFinished = false
    buildAwaitingCharacter = false
    buildLive = ""
    buildRunning = true
    busy = true
    buildJob = scope.launch {
        try {
            val c = campaignDao.getById(campaignId) ?: return@launch
            val stateObj = try { JSONObject(c.buildState.ifBlank { "{}" }) } catch (_: Throwable) { JSONObject() }
            val oldInput = BuildInput.fromJson(stateObj.optJSONObject("input") ?: JSONObject())
            val updatedInput = oldInput.copy(
                ownCharacter = true,
                charName = charName.trim().ifBlank { "Adventurer" },
                charLevel = charLevel.coerceIn(1, 20),
                charRace = charRace.trim(),
                charClass = charClass.trim(),
                charBackground = charBackground.trim(),
                charFeats = charFeats,
                charNotes = charNotes.trim(),
                charFaction = charFaction.trim(),
                charFaith = charFaith.trim()
            )
            stateObj.put("input", updatedInput.toJson())
            stateObj.remove("awaitingCharacterCreation")
            val newStateStr = stateObj.toString()
            campaignDao.save(c.copy(buildState = newStateStr, updatedAt = System.currentTimeMillis()))
            buildSteps = stepsFromState(newStateStr)
            runBuild(campaignId)
            val updatedCamp = campaignDao.getById(campaignId)
            if (updatedCamp != null && !updatedCamp.buildIncomplete()) {
                startBuiltCampaign(campaignId)
                onReadyToPlay()
            }
        } catch (t: Throwable) {
            buildError = t.message ?: t::class.simpleName
        }
    }
}

fun ChatViewModel.startBuildService() {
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

fun ChatViewModel.stopBuildService() {
    try {
        val context = getApplication<Application>()
        context.stopService(Intent(context, CampaignBuildService::class.java))
    } catch (_: Throwable) {}
}

fun ChatViewModel.startCampaignBuild(input: BuildInput) {
    if (!ready || busy || buildRunning) return
    startBuildService()
    val id = java.util.UUID.randomUUID().toString()
    val now = System.currentTimeMillis()
    val state = JSONObject().put("input", input.toJson()).put("done", JSONArray()).toString()
    buildCampaignId = id
    buildSteps = stepsFromState(state)
    buildError = null
    buildFinished = false
    buildAwaitingCharacter = false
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

fun ChatViewModel.resumeCampaignBuild(id: String) {
    if (!ready || busy || buildRunning) return
    startBuildService()
    buildCampaignId = id
    buildError = null
    buildFinished = false
    buildAwaitingCharacter = false
    buildLive = ""
    buildRunning = true
    busy = true
    buildJob = scope.launch {
        buildSteps = stepsFromState(campaignDao.getById(id)?.buildState.orEmpty())
        runBuild(id)
    }
}

fun ChatViewModel.openBuildProgress(id: String) {
    if (buildRunning) return
    buildCampaignId = id
    buildError = null
    buildLive = ""
    scope.launch {
        val c = campaignDao.getById(id)
        buildSteps = stepsFromState(c?.buildState.orEmpty())
        if (c != null) {
            loadBuildReviewState(id)
            buildResumability = CampaignBuilder.assessResumability(c)
        }
        val finished = c != null && !c.buildIncomplete() && !buildAwaitingCharacter
        buildFinished = finished
    }
}

fun ChatViewModel.discardUnfinishedBuild(id: String, onDone: () -> Unit = {}) {
    if (buildRunning) return
    scope.launch {
        try {
            campaignDao.delete(id)
        } catch (_: Throwable) {}
        if (buildCampaignId == id) {
            buildCampaignId = null
            buildSteps = emptyList()
            buildError = null
            buildFinished = false
            buildResumability = CampaignBuilder.BuildResumability.Complete
        }
        onDone()
    }
}

fun ChatViewModel.restartBuildFromScratch(id: String) {
    if (!ready || busy || buildRunning) return
    scope.launch {
        val c = campaignDao.getById(id) ?: return@launch
        val savedInput = runCatching {
            val st = JSONObject(c.buildState.ifBlank { "{}" })
            BuildInput.fromJson(st.optJSONObject("input") ?: JSONObject())
        }.getOrElse { BuildInput(name = c.name, idea = c.premise) }
        val freshState = JSONObject().put("input", savedInput.toJson()).put("done", JSONArray()).toString()
        campaignDao.save(c.copy(buildState = freshState, updatedAt = System.currentTimeMillis()))
        buildSteps = stepsFromState(freshState)
        buildResumability = CampaignBuilder.assessResumability(c.copy(buildState = freshState))
        resumeCampaignBuild(id)
    }
}

fun ChatViewModel.cancelBuild() {
    buildJob?.cancel()
}

private suspend fun ChatViewModel.persistSession0Draft(
    campaignId: String,
    input: BuildInput,
    messages: List<Session0Message>,
    canon: CampaignCanon,
    session0Active: Boolean
) {
    val existing = campaignDao.getById(campaignId) ?: return
    val stateObj = runCatching { JSONObject(existing.buildState.ifBlank { "{}" }) }.getOrDefault(JSONObject())
    stateObj.put("input", input.toJson())
    stateObj.put("session0Active", session0Active)
    stateObj.put("session0Messages", Session0Message.listToJson(messages))
    if (canon.hasContent()) {
        stateObj.put("canon", canon.toJson())
    }
    if (!stateObj.has("done")) {
        stateObj.put("done", JSONArray())
    }
    val derivedPremise = existing.premise.ifBlank {
        canon.settingAndTone.ifBlank { canon.coreThemes }.take(300)
    }
    campaignDao.save(
        existing.copy(
            premise = derivedPremise,
            buildState = stateObj.toString(),
            updatedAt = System.currentTimeMillis()
        )
    )
}

private suspend fun ChatViewModel.session0LlmCall(
    system: String,
    userPrompt: String,
    settings: GenSettings,
    onStream: (String) -> Unit
): String {
    var out = ""
    onStream("")
    try {
        LlmEngineQueue.runExclusive {
            conversation?.close()
            conversation = null
            val e = ensureEngine(vision = LlmEngineManager.VisionRequirement.TEXT_ONLY)
            e.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(system),
                    thinkingConfig = ThinkingConfig(enableThinking = settings.thinking),
                    samplerConfig = SamplerConfig(
                        topK = settings.topK,
                        topP = settings.topP.toDouble(),
                        temperature = settings.temperature.toDouble()
                    ),
                    maxOutputToken = settings.maxTokens
                )
            ).use { c ->
                c.sendMessageStream(userPrompt).collect { chunk ->
                    out += chunk.toString()
                    onStream(BeatTextCleaner.stripMarkdown(out))
                }
            }
        }
    } finally {
        engine?.let { eng ->
            try { conversation = newConversation(eng) } catch (_: Throwable) {}
        }
    }
    return out.trim()
}

fun ChatViewModel.startSession0(input: BuildInput) {
    if (!ready || busy || buildRunning || session0Busy) return
    val id = java.util.UUID.randomUUID().toString()
    val now = System.currentTimeMillis()
    val openWorldInput = input.copy(length = "Open world")
    val initState = JSONObject()
        .put("input", openWorldInput.toJson())
        .put("session0Active", true)
        .put("session0Messages", JSONArray())
        .put("done", JSONArray())
        .toString()

    session0CampaignId = id
    session0Input = openWorldInput
    session0Messages = emptyList()
    session0Streaming = ""
    session0Error = null
    session0Canon = CampaignCanon()
    session0Distilling = false
    session0ReviewingCanon = false
    session0Busy = true
    busy = true

    session0Job = scope.launch {
        try {
            campaignDao.save(
                CampaignEntity(
                    id = id,
                    name = openWorldInput.name.ifBlank { "Open World Draft" },
                    premise = openWorldInput.idea.take(300),
                    createdAt = now,
                    updatedAt = now,
                    buildState = initState
                )
            )
            val raw = session0LlmCall(
                system = Session0Prompts.SYSTEM_PROMPT,
                userPrompt = Session0Prompts.openingUserPrompt(openWorldInput),
                settings = DndConfig.SESSION0_CHAT,
                onStream = { session0Streaming = it }
            )
            val (body, suggestions) = Session0Prompts.parseReply(raw)
            val updated = listOf(Session0Message(fromUser = false, text = body, suggestions = suggestions))
            session0Messages = updated
            persistSession0Draft(id, openWorldInput, updated, session0Canon, session0Active = true)
        } catch (c: CancellationException) {
            session0Error = "Paused."
        } catch (t: Throwable) {
            session0Error = t.message ?: t::class.simpleName
        } finally {
            session0Streaming = ""
            session0Busy = false
            busy = false
        }
    }
}

fun ChatViewModel.openSession0Draft(campaignId: String) {
    if (buildRunning || session0Busy) return
    session0CampaignId = campaignId
    session0Error = null
    session0Streaming = ""
    session0ReviewingCanon = false
    session0Distilling = false

    scope.launch {
        val camp = campaignDao.getById(campaignId) ?: return@launch
        val stateObj = runCatching { JSONObject(camp.buildState.ifBlank { "{}" }) }.getOrDefault(JSONObject())
        val input = BuildInput.fromJson(stateObj.optJSONObject("input") ?: JSONObject())
        val msgs = Session0Message.listFromJson(stateObj.optJSONArray("session0Messages"))
        val canon = CampaignCanon.fromJson(stateObj.optJSONObject("canon"))
        session0Input = input
        session0Messages = msgs
        session0Canon = canon

        if (msgs.isEmpty() && ready && !busy) {
            session0Busy = true
            busy = true
            try {
                val raw = session0LlmCall(
                    system = Session0Prompts.SYSTEM_PROMPT,
                    userPrompt = Session0Prompts.openingUserPrompt(input),
                    settings = DndConfig.SESSION0_CHAT,
                    onStream = { session0Streaming = it }
                )
                val (body, suggestions) = Session0Prompts.parseReply(raw)
                val updated = listOf(Session0Message(fromUser = false, text = body, suggestions = suggestions))
                session0Messages = updated
                persistSession0Draft(campaignId, input, updated, canon, session0Active = true)
            } catch (t: Throwable) {
                session0Error = t.message ?: t::class.simpleName
            } finally {
                session0Streaming = ""
                session0Busy = false
                busy = false
            }
        }
    }
}

fun ChatViewModel.sendSession0Message(userText: String) {
    val clean = userText.trim()
    val campaignId = session0CampaignId ?: return
    if (clean.isBlank() || !ready || busy || session0Busy) return

    val historyBefore = session0Messages
    val withUser = historyBefore + Session0Message(fromUser = true, text = clean)
    session0Messages = withUser
    session0Error = null
    session0Streaming = ""
    session0Busy = true
    busy = true

    session0Job = scope.launch {
        try {
            persistSession0Draft(campaignId, session0Input, withUser, session0Canon, session0Active = true)
            val raw = session0LlmCall(
                system = Session0Prompts.SYSTEM_PROMPT,
                userPrompt = Session0Prompts.conversationTurnPrompt(session0Input, historyBefore, clean),
                settings = DndConfig.SESSION0_CHAT,
                onStream = { session0Streaming = it }
            )
            val (body, suggestions) = Session0Prompts.parseReply(raw)
            val updated = withUser + Session0Message(fromUser = false, text = body, suggestions = suggestions)
            session0Messages = updated
            persistSession0Draft(campaignId, session0Input, updated, session0Canon, session0Active = true)
        } catch (c: CancellationException) {
            session0Error = "Stopped."
        } catch (t: Throwable) {
            session0Error = t.message ?: t::class.simpleName
        } finally {
            session0Streaming = ""
            session0Busy = false
            busy = false
        }
    }
}

fun ChatViewModel.distillSession0Canon() {
    val campaignId = session0CampaignId ?: return
    if (!ready || busy || session0Busy) return

    session0ReviewingCanon = true
    session0Distilling = true
    session0Error = null
    session0Busy = true
    busy = true

    session0Job = scope.launch {
        try {
            val raw = session0LlmCall(
                system = Session0Prompts.DISTILL_SYSTEM_PROMPT,
                userPrompt = Session0Prompts.distillUserPrompt(session0Input, session0Messages),
                settings = DndConfig.SESSION0_DISTILL,
                onStream = { session0Streaming = it }
            )
            val parsed = Session0Prompts.parseDistilledCanon(raw)
            session0Canon = parsed
            persistSession0Draft(campaignId, session0Input, session0Messages, parsed, session0Active = true)
        } catch (c: CancellationException) {
            session0Error = "Cancelled canon review."
        } catch (t: Throwable) {
            session0Error = t.message ?: t::class.simpleName
        } finally {
            session0Streaming = ""
            session0Distilling = false
            session0Busy = false
            busy = false
        }
    }
}

fun ChatViewModel.updateSession0Canon(updated: CampaignCanon) {
    session0Canon = updated
    val campaignId = session0CampaignId ?: return
    scope.launch {
        persistSession0Draft(campaignId, session0Input, session0Messages, updated, session0Active = true)
    }
}

fun ChatViewModel.backToSession0Chat() {
    if (session0Distilling) return
    session0ReviewingCanon = false
}

fun ChatViewModel.commitSession0AndBuild(finalCanon: CampaignCanon, onStarted: () -> Unit) {
    val campaignId = session0CampaignId ?: return
    if (!ready || busy || buildRunning || session0Busy) return
    session0Canon = finalCanon
    scope.launch {
        persistSession0Draft(campaignId, session0Input, session0Messages, finalCanon, session0Active = false)
        session0ReviewingCanon = false
        resumeCampaignBuild(campaignId)
        onStarted()
    }
}

fun ChatViewModel.cancelSession0() {
    session0Job?.cancel()
}

fun splitOpeningScene(raw: String): Pair<String, String> {
    val clean = raw.trim()
    if (clean.isEmpty()) return "" to ""

    val sceneIdx = clean.indexOf("SCENE:", ignoreCase = true)
    val narrIdx = clean.indexOf("NARRATION:", ignoreCase = true)
    if (sceneIdx >= 0 && narrIdx >= 0) {
        return if (sceneIdx < narrIdx) {
            clean.substring(sceneIdx + 6, narrIdx).trim() to BeatTextCleaner.stripMarkdown(clean.substring(narrIdx + 10))
        } else {
            clean.substring(sceneIdx + 6).trim() to BeatTextCleaner.stripMarkdown(clean.substring(narrIdx + 10, sceneIdx))
        }
    } else if (narrIdx >= 0) {
        val scenePart = clean.substring(0, narrIdx).replace("SCENE:", "", ignoreCase = true).trim()
        return scenePart to BeatTextCleaner.stripMarkdown(clean.substring(narrIdx + 10))
    } else if (sceneIdx >= 0) {
        return clean.substring(sceneIdx + 6).trim() to ""
    }

    return "" to BeatTextCleaner.stripMarkdown(clean)
}

private suspend fun ChatViewModel.applyOpeningSceneToStoryRepository(
    campaignId: String,
    scenePart: String
) {
    val sceneFields = NoteFormat.parseContent(scenePart)
    val locName = sceneFields["Location"]?.trim().orEmpty()
    val presentStr = sceneFields["Present"].orEmpty()
    val npcNames = if (presentStr.isNotBlank()) {
        presentStr.split(",", ";", "and", "&")
            .map { it.trim().split("(", " - ").first().trim() }
            .filter { it.isNotBlank() && !it.equals("Player", ignoreCase = true) }
    } else emptyList()
    storyRepository.commitOpeningState(
        campaignId = campaignId,
        preferredLocationName = locName,
        preferredPresentNpcNames = npcNames,
        allowActiveQuest = true
    )
}

suspend fun ChatViewModel.repairStuckCampaign(campaignId: String, chatId: String) {
    val msgs = messageDao.observeForChat(chatId).first()
    val firstDmMsg = msgs.firstOrNull { !it.fromUser }
    if (firstDmMsg != null && (firstDmMsg.text.trim() == "The story begins." || firstDmMsg.text.trim() == "The story begins")) {
        val camp = campaignDao.getById(campaignId)
        val rawOpening = if (camp != null) {
            try {
                JSONObject(camp.buildState.ifBlank { "{}" }).optString("opening")
            } catch (_: Throwable) { "" }
        } else ""
        if (rawOpening.isNotBlank()) {
            val (scenePart, narrationPart) = splitOpeningScene(rawOpening)
            val realNarration = narrationPart.ifBlank { rawOpening }
            if (realNarration.isNotBlank()) {
                messageDao.save(firstDmMsg.copy(text = realNarration))
            }
            if (scenePart.isNotBlank()) {
                try {
                    applyOpeningSceneToStoryRepository(campaignId, scenePart)
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    android.util.Log.e("DndBuilderOps", "Could not apply opening location to Room", e)
                }
            }
        }
    }
}

fun ChatViewModel.startBuiltCampaign(campaignId: String) {
    if (busy || buildRunning) return
    scope.launch {
        try {
            val camp = campaignDao.getById(campaignId) ?: return@launch
            val rawOpening = try {
                JSONObject(camp.buildState.ifBlank { "{}" }).optString("opening")
            } catch (_: Throwable) { "" }

            val (scenePart, narrationPart) = splitOpeningScene(rawOpening)
            val firstNarration = narrationPart.ifBlank { rawOpening }

            val now = System.currentTimeMillis()
            val chatId = java.util.UUID.randomUUID().toString()

            if (scenePart.isNotBlank()) {
                try {
                    applyOpeningSceneToStoryRepository(campaignId, scenePart)
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    android.util.Log.e("DndBuilderOps", "Could not apply opening location to Room", e)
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
            syncCampaignCompanions(campaignId)
            runCatching {
                storyRepository.openCampaign(campaignId)
                val st = storyRepository.getState(campaignId)
                val fl = runCatching { org.json.JSONObject(st?.flags.orEmpty()) }.getOrDefault(org.json.JSONObject())
                if (!EpisodeRunner.isClosedCircleActive(fl)) {
                    SeasonEngine.ensureInitialSeasons(storyRepository, campaignId)
                }
            }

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
