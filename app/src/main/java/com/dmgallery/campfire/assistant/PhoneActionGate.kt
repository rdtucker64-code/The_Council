package com.dmgallery.campfire.assistant

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class OutwardActionKind(val displayName: String) {
    SEND_SMS("Send SMS"),
    DELETE_SMS("Delete SMS"),
    OPEN_SMS_THREAD("Open SMS Thread"),
    ADD_CONTACT("Add Contact"),
    EDIT_CONTACT("Edit Contact"),
    DELETE_CONTACT("Delete Contact"),
    COMPOSE_EMAIL("Compose Email"),
    CALENDAR_ADD("Add Calendar Event"),
    CALENDAR_REMINDER("Add Reminder"),
    CANCEL_REMINDER("Cancel Reminder"),
    SET_ALARM("Set Alarm"),
    DISMISS_ALARM("Dismiss Alarm"),
    SET_TIMER("Set Timer"),
    SAVE_NOTE("Save Note")
}

data class PendingOutwardAction(
    val id: String = UUID.randomUUID().toString(),
    val kind: OutwardActionKind,
    val title: String,
    val recipient: String,
    val content: String,
    val irreversible: Boolean,
    val irreversibilityLabel: String,
    val execute: () -> String,
    val diffLines: List<String> = emptyList(),
    val warning: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long = createdAtMs + PhoneActionGate.DEFAULT_PENDING_TTL_MS
)

data class ActionAuditEntry(
    val timestampMs: Long,
    val source: String,
    val kind: String,
    val recipient: String,
    val summary: String,
    val outcome: String
)

/**
 * Append-only local audit log for phone-agent outward action decisions
 * (approved, declined, blocked).
 */
object PhoneActionAuditLog {
    private const val FILE_NAME = "phone_agent_audit.jsonl"
    private val lock = Any()

    fun getFile(context: Context): File = File(context.filesDir, FILE_NAME)

    fun append(context: Context, entry: ActionAuditEntry) = synchronized(lock) {
        try {
            val obj = JSONObject().apply {
                put("timestampMs", entry.timestampMs)
                put("source", entry.source)
                put("kind", entry.kind)
                put("recipient", entry.recipient)
                put("summary", entry.summary)
                put("outcome", entry.outcome)
            }
            val file = getFile(context)
            file.parentFile?.mkdirs()
            file.appendText(obj.toString() + "\n")
        } catch (t: Throwable) {
            try {
                Log.w("PhoneActionAuditLog", "Failed to write audit entry: ${t.message}")
            } catch (_: Throwable) {
                // Ignore unstubbed Log in JVM unit tests
            }
        }
    }

    fun readAll(context: Context): List<ActionAuditEntry> = synchronized(lock) {
        val file = getFile(context)
        if (!file.exists()) return emptyList()
        return try {
            file.readLines()
                .filter { it.isNotBlank() }
                .mapNotNull { line ->
                    try {
                        val obj = JSONObject(line)
                        ActionAuditEntry(
                            timestampMs = obj.optLong("timestampMs", 0L),
                            source = obj.optString("source", ""),
                            kind = obj.optString("kind", ""),
                            recipient = obj.optString("recipient", ""),
                            summary = obj.optString("summary", ""),
                            outcome = obj.optString("outcome", "")
                        )
                    } catch (_: Throwable) {
                        null
                    }
                }
        } catch (_: Throwable) {
            emptyList()
        }
    }
}

/**
 * Explicit user-approval gate for outward phone actions.
 *
 * Actions staged through this gate NEVER execute until [approve] is called.
 * Every approved, declined, or TurnGuard-blocked decision is written to [PhoneActionAuditLog].
 */
class PhoneActionGate(
    private val context: Context,
    val source: String = "overlay",
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val ttlMs: Long = DEFAULT_PENDING_TTL_MS,
    private val onPendingAction: (PendingOutwardAction) -> Unit = {}
) {
    companion object {
        const val DEFAULT_PENDING_TTL_MS = 5 * 60_000L
        private const val MAX_PROCESSED_IDS = 200
    }

    private val pending = LinkedHashMap<String, PendingOutwardAction>()
    private val processedIds = LinkedHashSet<String>()
    private val lock = Any()

    private fun recordProcessedLocked(actionId: String) {
        processedIds.add(actionId)
        while (processedIds.size > MAX_PROCESSED_IDS) {
            val oldest = processedIds.firstOrNull() ?: break
            processedIds.remove(oldest)
        }
    }

    private fun expireStaleLocked(nowMs: Long): List<PendingOutwardAction> {
        val expired = mutableListOf<PendingOutwardAction>()
        val it = pending.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            if (nowMs > entry.value.expiresAtMs) {
                expired.add(entry.value)
                recordProcessedLocked(entry.key)
                it.remove()
            }
        }
        return expired
    }

    private fun auditAction(action: PendingOutwardAction, outcome: String, nowMs: Long = clock()) {
        PhoneActionAuditLog.append(
            context,
            ActionAuditEntry(
                timestampMs = nowMs,
                source = source,
                kind = action.kind.name,
                recipient = action.recipient,
                summary = action.title + if (action.content.isNotBlank()) ": ${action.content.take(120)}" else "",
                outcome = outcome
            )
        )
    }

    fun pendingCount(): Int {
        val now = clock()
        val expired = synchronized(lock) { expireStaleLocked(now) }
        expired.forEach { auditAction(it, "expired", now) }
        return synchronized(lock) { pending.size }
    }

    fun getPending(actionId: String): PendingOutwardAction? {
        val now = clock()
        val expired = synchronized(lock) { expireStaleLocked(now) }
        expired.forEach { auditAction(it, "expired", now) }
        return synchronized(lock) { pending[actionId] }
    }

    fun currentPending(): PendingOutwardAction? {
        val now = clock()
        val expired = synchronized(lock) { expireStaleLocked(now) }
        expired.forEach { auditAction(it, "expired", now) }
        return synchronized(lock) { pending.values.lastOrNull() }
    }

    fun requestApproval(
        kind: OutwardActionKind,
        title: String,
        recipient: String,
        content: String,
        irreversible: Boolean,
        irreversibilityLabel: String,
        diffLines: List<String> = emptyList(),
        warning: String? = null,
        execute: () -> String
    ): String {
        val now = clock()
        val action = PendingOutwardAction(
            kind = kind,
            title = title,
            recipient = recipient,
            content = content,
            irreversible = irreversible,
            irreversibilityLabel = irreversibilityLabel,
            execute = execute,
            diffLines = diffLines,
            warning = warning?.takeIf { it.isNotBlank() },
            createdAtMs = now,
            expiresAtMs = now + ttlMs.coerceAtLeast(1L)
        )
        val superseded = mutableListOf<Pair<PendingOutwardAction, String>>()
        synchronized(lock) {
            for (old in pending.values) {
                val reason = if (now > old.expiresAtMs) "expired" else "replaced"
                superseded.add(old to reason)
                recordProcessedLocked(old.id)
            }
            pending.clear()
            pending[action.id] = action
        }
        for ((old, reason) in superseded) {
            auditAction(old, reason, now)
        }
        onPendingAction(action)
        val target = if (recipient.isNotBlank()) " for $recipient" else ""
        return "AWAITING_USER_APPROVAL: Prepared $title$target. Waiting for user to tap Approve or Decline."
    }

    fun approve(actionId: String): String {
        val now = clock()
        var expiredAction: PendingOutwardAction? = null
        var alreadyProcessed = false
        val action = synchronized(lock) {
            if (actionId in processedIds) {
                alreadyProcessed = true
                null
            } else {
                val removed = pending.remove(actionId)
                if (removed == null) {
                    null
                } else {
                    recordProcessedLocked(actionId)
                    if (now > removed.expiresAtMs) {
                        expiredAction = removed
                        null
                    } else {
                        removed
                    }
                }
            }
        }
        if (alreadyProcessed) {
            return "Action already processed."
        }
        expiredAction?.let {
            auditAction(it, "expired", now)
            return "Approval expired. Please ask again if you still want to run this action."
        }
        val toRun = action ?: return "No pending action found."
        val result = try {
            toRun.execute()
        } catch (t: Throwable) {
            AssistantErrorMapper.toUserSafeMessage(t, "Could not complete that action. Please try again.")
        }
        auditAction(toRun, "approved", now)
        return result
    }

    fun decline(actionId: String): String {
        val now = clock()
        var alreadyProcessed = false
        val action = synchronized(lock) {
            if (actionId in processedIds) {
                alreadyProcessed = true
                null
            } else {
                val removed = pending.remove(actionId)
                if (removed != null) {
                    recordProcessedLocked(actionId)
                }
                removed
            }
        }
        if (alreadyProcessed) {
            return "Action already processed."
        }
        val declined = action ?: return "No pending action found."
        auditAction(declined, "declined", now)
        return "Action cancelled by user."
    }

    fun recordBlocked(kind: OutwardActionKind, recipient: String, summary: String) {
        PhoneActionAuditLog.append(
            context,
            ActionAuditEntry(
                timestampMs = clock(),
                source = source,
                kind = kind.name,
                recipient = recipient,
                summary = summary.take(160),
                outcome = "blocked"
            )
        )
    }
}

/**
 * User-safe error mapper for the assistant overlay and engine lifecycle status.
 * Mirrors EstimatorErrorMapper so raw native/LiteRT/JNI/stack-trace text never leaks to UI or TTS.
 */
object AssistantErrorMapper {
    private const val TAG = "AssistantError"

    private val TECHNICAL_ERROR_PATTERNS = listOf(
        "nativeSendMessageAsync",
        "FAILED_PRECONDITION",
        "Execution manager",
        "LiteRt",
        "litertlm",
        "JNI",
        "IllegalStateException",
        "NullPointerException",
        "JSONException",
        "RuntimeException",
        "CancellationException",
        "OutOfMemoryError",
        "FileNotFoundException",
        "java.lang.",
        "kotlin.",
        "android.",
        "com.google.ai.",
        "at com.",
        "stacktrace"
    )

    fun isRawTechnicalMessage(msg: String?): Boolean {
        if (msg.isNullOrBlank()) return true
        return TECHNICAL_ERROR_PATTERNS.any { msg.contains(it, ignoreCase = true) }
    }

    fun toUserSafeMessage(
        t: Throwable?,
        fallback: String = "The assistant model is temporarily busy. Please try again in a moment."
    ): String {
        val raw = t?.message?.trim()
        if (t != null) {
            try {
                Log.w(TAG, "Assistant error intercepted: ${t::class.java.simpleName}: $raw")
            } catch (_: Throwable) {
                // Ignore unstubbed Log in JVM unit tests
            }
        }
        return sanitizeMessage(raw, fallback)
    }

    fun sanitizeMessage(
        raw: String?,
        fallback: String = "The assistant model is temporarily busy. Please try again in a moment."
    ): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return fallback

        val lower = trimmed.lowercase()
        return when {
            lower.contains("crashed on load") || lower.contains("model manager") ->
                "No model is ready right now. Open Model Manager to pick one."
            lower.contains("image generation") ->
                "The model is paused to free memory for image generation."
            lower.contains("not found") && lower.contains("model") ->
                "Model file is missing. Open Model Manager to download or select one."
            lower.contains("execution manager") || lower.contains("nativesendmessageasync") ||
                lower.contains("failed_precondition") || lower.contains("litert") ->
                "The assistant model is temporarily unavailable or busy. Please wait a moment and try again."
            lower.contains("outofmemory") || lower.contains("oom") ->
                "The device is low on memory right now. Close other apps and try again."
            lower.contains("timeout") || lower.contains("timed out") ->
                "The assistant took too long to respond. Please try again."
            isRawTechnicalMessage(trimmed) -> fallback
            else -> trimmed
        }
    }
}
