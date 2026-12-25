package com.dmgallery.campfire.assistant

import android.content.Context
import com.dmgallery.campfire.AlarmTools
import com.dmgallery.campfire.AssistantPromptAssembler
import com.dmgallery.campfire.CalculateTools
import com.dmgallery.campfire.CalendarTools
import com.dmgallery.campfire.ChatClarificationTools
import com.dmgallery.campfire.DateTimeTools
import com.dmgallery.campfire.GatedTool
import com.dmgallery.campfire.GmailTools
import com.dmgallery.campfire.ProfileEntity
import com.dmgallery.campfire.ReminderTools
import com.dmgallery.campfire.SamsungNotesTools
import com.dmgallery.campfire.SmsTools
import com.dmgallery.campfire.ToolGate
import com.dmgallery.campfire.TurnGuard
import com.dmgallery.campfire.estimator.Question
import com.google.ai.edge.litertlm.ToolProvider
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
        val turnGuard: TurnGuard
    )

    data class SanitizedOverlayReply(
        val text: String,
        val clarifyQuestion: Question? = null,
        val hadClarifyMarkers: Boolean = false
    )

    fun planTurn(
        userMessage: String,
        profile: ProfileEntity?,
        todayStr: String = ""
    ): OverlayTurnPlan {
        val selectedTools = ToolGate.selectTools(
            userMessage = userMessage,
            profile = profile,
            hasAttachment = false,
            allowEstimatorTool = true
        )
        val basePrompt = profile?.systemPrompt?.takeIf { it.isNotBlank() }
            ?: AssistantPromptAssembler.DEFAULT_PERSONALITY_PROMPT
        val prompt = AssistantPromptAssembler.assemble(
            basePrompt = basePrompt,
            todayStr = todayStr,
            gatedTools = selectedTools,
            includeClarifyHint = true,
            responseBudgetTokens = profile?.maxTokens ?: 512
        )
        return OverlayTurnPlan(
            systemPrompt = prompt,
            gatedTools = selectedTools,
            turnGuard = TurnGuard()
        )
    }

    fun buildToolProviders(
        context: Context,
        plan: OverlayTurnPlan,
        actionGate: PhoneActionGate,
        onSources: (String) -> Unit = {}
    ): List<ToolProvider> {
        val toolList = mutableListOf<ToolProvider>()
        fun safeTool(block: () -> ToolProvider): ToolProvider? = try { block() } catch (_: Exception) { null }

        if (GatedTool.DATE_TIME in plan.gatedTools) {
            safeTool { tool(DateTimeTools(onSources = onSources)) }?.let { toolList.add(it) }
        }
        if (GatedTool.CALCULATE in plan.gatedTools) {
            safeTool { tool(CalculateTools(onSources = onSources)) }?.let { toolList.add(it) }
        }
        if (GatedTool.PHONE in plan.gatedTools) {
            safeTool {
                tool(CalendarTools(context, onSources = onSources, turnGuard = plan.turnGuard, actionGate = actionGate))
            }?.let { toolList.add(it) }
            safeTool {
                tool(AlarmTools(context, turnGuard = plan.turnGuard, onSources = onSources, actionGate = actionGate))
            }?.let { toolList.add(it) }
            safeTool {
                tool(ReminderTools(context, turnGuard = plan.turnGuard, onSources = onSources, actionGate = actionGate))
            }?.let { toolList.add(it) }
            safeTool {
                tool(SamsungNotesTools(context, turnGuard = plan.turnGuard, onSources = onSources, actionGate = actionGate))
            }?.let { toolList.add(it) }
        }
        if (GatedTool.CONTACTS in plan.gatedTools) {
            safeTool {
                tool(SmsTools(context, turnGuard = plan.turnGuard, onSources = onSources, actionGate = actionGate))
            }?.let { toolList.add(it) }
            safeTool {
                tool(GmailTools(context, turnGuard = plan.turnGuard, onSources = onSources, actionGate = actionGate))
            }?.let { toolList.add(it) }
        }
        if (GatedTool.ESTIMATOR in plan.gatedTools) {
            safeTool {
                tool(EstimatorAgentTools(context, onSources = onSources))
            }?.let { toolList.add(it) }
        }

        return toolList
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
