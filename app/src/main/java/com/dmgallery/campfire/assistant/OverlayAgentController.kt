package com.dmgallery.campfire.assistant

import android.content.Context
import com.dmgallery.campfire.AssistantPromptAssembler
import com.dmgallery.campfire.CalculateTools
import com.dmgallery.campfire.ChatClarificationTools
import com.dmgallery.campfire.DateTimeTools
import com.dmgallery.campfire.GatedTool
import com.dmgallery.campfire.KbEntryEntity
import com.dmgallery.campfire.ProfileEntity
import com.dmgallery.campfire.ToolGate
import com.dmgallery.campfire.TurnGuard
import com.dmgallery.campfire.estimator.Question
import com.dmgallery.campfire.search.PreTurnKbRecall
import com.dmgallery.campfire.search.SearchIntentRouter
import com.dmgallery.campfire.search.SearchResultFormatter
import com.dmgallery.campfire.search.SearchToolSpine
import com.dmgallery.campfire.search.UnifiedSearchResult
import com.dmgallery.campfire.search.UnifiedSearchRouter
import com.google.ai.edge.litertlm.ToolProvider
import com.google.ai.edge.litertlm.ToolSet
import com.google.ai.edge.litertlm.tool

/**
 * Shared guard, prompt, tool-rationing, and reply-sanitizing spine for the
 * side-button assistant overlay. Mirrors main chat behavior so the overlay never
 * dumps all tools unconditionally or bypasses ToolGate / profile toggles / TurnGuard.
 */
object OverlayAgentController {

    data class OverlayTurnPlan(
        val systemPrompt: String,
        val gatedTools: Set<GatedTool>,
        val turnGuard: TurnGuard,
        val searchForceRouted: Boolean = false,
        val searchDisabledInProfile: Boolean = false,
        val preTurnReferenceBlock: String = "",
        val recalledKbNoteIds: Set<String> = emptySet(),
        val routingStatusLine: String = "",
        val preFetchedSearchResult: UnifiedSearchResult? = null
    )

    data class SanitizedOverlayReply(
        val text: String,
        val clarifyQuestion: Question? = null,
        val hadClarifyMarkers: Boolean = false
    )

    fun planTurn(
        userMessage: String,
        profile: ProfileEntity?,
        todayStr: String = "",
        phoneCapabilities: PhoneCapabilitySnapshot? = null,
        kbNotes: List<KbEntryEntity> = emptyList(),
        searchRouter: UnifiedSearchRouter? = null,
        recentUserContext: String = ""
    ): OverlayTurnPlan {
        val searchEnabled = SearchToolSpine.isSearchEnabledForProfile(profile)
        val explicitIntent = SearchIntentRouter.extractExplicitSearch(
            userMessage = userMessage,
            recentUserContext = recentUserContext
        )
        val kbRecall: PreTurnKbRecall = if (kbNotes.isNotEmpty() && !com.dmgallery.campfire.DynamicRetriever.shouldSkipRetrieval(userMessage)) {
            SearchResultFormatter.buildPreTurnKbRecall(
                allNotes = kbNotes,
                promptText = userMessage
            )
        } else {
            PreTurnKbRecall("", emptyList(), emptySet())
        }

        var searchForceRouted = false
        var preTurnRefBlock = kbRecall.fencedBlock
        var recalledIds = kbRecall.recalledNoteIds
        var routingStatus = ""
        var preFetchedResult: UnifiedSearchResult? = null

        if (explicitIntent != null) {
            if (!searchEnabled) {
                routingStatus = SearchToolSpine.SEARCH_DISABLED_STATUS
            } else if (searchRouter != null) {
                val res = searchRouter.searchBlocking(
                    query = explicitIntent.query,
                    scope = explicitIntent.scope,
                    preTurnKbCandidates = kbRecall.candidates
                )
                searchForceRouted = true
                preFetchedResult = res
                preTurnRefBlock = res.fencedBlock
                recalledIds = res.selectedHits.mapNotNull { it.noteId.takeIf { id -> id.isNotBlank() } }.toSet()
                routingStatus = res.routingStatusLine
            }
        }

        val selectedTools = ToolGate.selectTools(
            userMessage = userMessage,
            profile = profile,
            hasAttachment = false,
            allowEstimatorTool = true,
            searchForceRouted = searchForceRouted
        )
        val basePrompt = profile?.systemPrompt?.takeIf { it.isNotBlank() }
            ?: AssistantPromptAssembler.DEFAULT_PERSONALITY_PROMPT
        val prompt = AssistantPromptAssembler.assemble(
            basePrompt = basePrompt,
            todayStr = todayStr,
            gatedTools = selectedTools,
            includeClarifyHint = true,
            responseBudgetTokens = profile?.maxTokens ?: 512,
            phoneCapabilities = phoneCapabilities,
            contactsOrSmsIntent = ToolGate.hasContactsOrSmsIntent(userMessage),
            searchForceRouted = searchForceRouted,
            searchDisabledInProfile = !searchEnabled && (explicitIntent != null || !com.dmgallery.campfire.DynamicRetriever.shouldSkipRetrieval(userMessage))
        )
        return OverlayTurnPlan(
            systemPrompt = prompt,
            gatedTools = selectedTools,
            turnGuard = TurnGuard(),
            searchForceRouted = searchForceRouted,
            searchDisabledInProfile = !searchEnabled,
            preTurnReferenceBlock = preTurnRefBlock,
            recalledKbNoteIds = recalledIds,
            routingStatusLine = routingStatus,
            preFetchedSearchResult = preFetchedResult
        )
    }

    /**
     * Builds the second-pass OverlayTurnPlan after [com.dmgallery.campfire.search.PseudoToolCallInterceptor]
     * intercepts a plain-text `search(...)` pseudo-call from pass 1.
     */
    fun planInterceptedSearchPass(
        userMessage: String,
        profile: ProfileEntity?,
        searchResult: UnifiedSearchResult,
        todayStr: String = "",
        phoneCapabilities: PhoneCapabilitySnapshot? = null,
        turnGuard: TurnGuard = TurnGuard()
    ): OverlayTurnPlan {
        val selectedTools = ToolGate.selectTools(
            userMessage = userMessage,
            profile = profile,
            hasAttachment = false,
            allowEstimatorTool = true,
            searchForceRouted = true
        )
        val basePrompt = profile?.systemPrompt?.takeIf { it.isNotBlank() }
            ?: AssistantPromptAssembler.DEFAULT_PERSONALITY_PROMPT
        val prompt = AssistantPromptAssembler.assemble(
            basePrompt = basePrompt,
            todayStr = todayStr,
            gatedTools = selectedTools,
            includeClarifyHint = false,
            responseBudgetTokens = profile?.maxTokens ?: 512,
            phoneCapabilities = phoneCapabilities,
            contactsOrSmsIntent = ToolGate.hasContactsOrSmsIntent(userMessage),
            searchForceRouted = true,
            searchDisabledInProfile = false
        )
        val recalledIds = searchResult.selectedHits
            .mapNotNull { it.noteId.takeIf { id -> id.isNotBlank() } }
            .toSet()
        return OverlayTurnPlan(
            systemPrompt = prompt,
            gatedTools = selectedTools,
            turnGuard = turnGuard,
            searchForceRouted = true,
            searchDisabledInProfile = false,
            preTurnReferenceBlock = searchResult.fencedBlock,
            recalledKbNoteIds = recalledIds,
            routingStatusLine = searchResult.routingStatusLine,
            preFetchedSearchResult = searchResult
        )
    }

    fun buildToolSets(
        context: Context,
        plan: OverlayTurnPlan,
        actionGate: PhoneActionGate,
        searchRouter: UnifiedSearchRouter? = null,
        onSources: (String) -> Unit = {},
        onPhoneReadUsed: () -> Unit = {},
        onPermissionRequired: (List<String>) -> Unit = {},
        contactsProvider: ContactsProvider = AndroidContactsProvider(context),
        smsProvider: SmsProvider = AndroidSmsProvider(context),
        permissionChecker: PhonePermissionChecker = AndroidPhonePermissionChecker(context)
    ): List<ToolSet> {
        val toolSets = mutableListOf<ToolSet>()
        if (GatedTool.SEARCH in plan.gatedTools && searchRouter != null) {
            toolSets.add(
                SearchToolSpine.buildSearchToolSet(
                    router = searchRouter,
                    excludeNoteIds = plan.recalledKbNoteIds,
                    onRoutingStatus = onSources,
                    preFetchedResult = plan.preFetchedSearchResult
                )
            )
        }
        if (GatedTool.DATE_TIME in plan.gatedTools) {
            toolSets.add(DateTimeTools(onSources = onSources))
        }
        if (GatedTool.CALCULATE in plan.gatedTools) {
            toolSets.add(CalculateTools(onSources = onSources))
        }
        toolSets.addAll(
            PhoneToolsSpine.buildContactsAndPhoneToolSets(
                context = context,
                gatedTools = plan.gatedTools,
                turnGuard = plan.turnGuard,
                actionGate = actionGate,
                onSources = { _, msg -> onSources(msg) },
                onPhoneReadUsed = onPhoneReadUsed,
                onPermissionRequired = onPermissionRequired,
                contactsProvider = contactsProvider,
                smsProvider = smsProvider,
                permissionChecker = permissionChecker
            )
        )
        if (GatedTool.ESTIMATOR in plan.gatedTools) {
            toolSets.add(EstimatorAgentTools(context, onSources = onSources))
        }
        return toolSets
    }

    fun buildToolProviders(
        context: Context,
        plan: OverlayTurnPlan,
        actionGate: PhoneActionGate,
        searchRouter: UnifiedSearchRouter? = null,
        onSources: (String) -> Unit = {},
        onPhoneReadUsed: () -> Unit = {},
        onPermissionRequired: (List<String>) -> Unit = {},
        contactsProvider: ContactsProvider = AndroidContactsProvider(context),
        smsProvider: SmsProvider = AndroidSmsProvider(context),
        permissionChecker: PhonePermissionChecker = AndroidPhonePermissionChecker(context)
    ): List<ToolProvider> {
        return buildToolSets(
            context = context,
            plan = plan,
            actionGate = actionGate,
            searchRouter = searchRouter,
            onSources = onSources,
            onPhoneReadUsed = onPhoneReadUsed,
            onPermissionRequired = onPermissionRequired,
            contactsProvider = contactsProvider,
            smsProvider = smsProvider,
            permissionChecker = permissionChecker
        ).mapNotNull { ts ->
            try { tool(ts) } catch (_: Exception) { null }
        }
    }

    fun sanitizeReply(
        rawReply: String,
        userMessage: String,
        fromClarifyChip: Boolean = false
    ): SanitizedOverlayReply {
        val extracted = ChatClarificationTools.extractClarifyMarkers(rawReply, maxQuestions = 1)
        val suppressed = ChatClarificationTools.shouldSuppressClarifyPopup(
            userMessage = userMessage,
            fromClarifySheet = fromClarifyChip
        )
        val question = if (!suppressed) extracted.questions.firstOrNull() else null
        val cleanedText = extracted.cleanedText
            .ifBlank { if (question != null) "Quick follow-up so I can narrow this down:" else "" }
            .trim()
        return SanitizedOverlayReply(
            text = cleanedText,
            clarifyQuestion = question,
            hadClarifyMarkers = extracted.hadMarkers
        )
    }

    fun formatEngineStatusLabel(status: LlmEngineManagerStatus): String = when (status.state) {
        com.dmgallery.campfire.LlmEngineManager.EngineLifecycleState.UNLOADED -> "Standby — loads on first question"
        com.dmgallery.campfire.LlmEngineManager.EngineLifecycleState.LOADING -> "Warming up model..."
        com.dmgallery.campfire.LlmEngineManager.EngineLifecycleState.READY -> "Ready"
        com.dmgallery.campfire.LlmEngineManager.EngineLifecycleState.BUSY -> status.message.ifBlank { "Thinking..." }
        com.dmgallery.campfire.LlmEngineManager.EngineLifecycleState.ERROR ->
            AssistantErrorMapper.sanitizeMessage(status.message, "Model unavailable right now.")
    }
}

private typealias LlmEngineManagerStatus = com.dmgallery.campfire.LlmEngineManager.EngineStatus
