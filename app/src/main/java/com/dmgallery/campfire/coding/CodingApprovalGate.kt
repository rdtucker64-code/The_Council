package com.dmgallery.campfire.coding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * Categories of Coding Agent actions that require explicit user permission before executing.
 */
enum class CodingApprovalType(val badgeLabel: String) {
    RUN_TERMUX_SCRIPT("In-App Termux Script"),
    WEB_SEARCH("External Web Search"),
    INTERNAL_FILE_SEARCH("Phone File Search"),
    INTERNAL_FILE_IMPORT("Read Phone File to Sandbox")
}

/**
 * Represents a pending permission request from the Coding Agent to the user.
 */
data class CodingApprovalRequest(
    val id: String = UUID.randomUUID().toString(),
    val type: CodingApprovalType,
    val title: String,
    val summary: String,
    val payloadPreview: String,
    val payloadLabel: String = "Details",
    val isPayloadEditable: Boolean = true
)

/**
 * User's decision on a [CodingApprovalRequest].
 */
data class CodingApprovalDecision(
    val approved: Boolean,
    val editedPayload: String? = null,
    val reason: String = ""
)

/**
 * Thread-safe, fail-closed permission gate for the Coding Agent Suite.
 *
 * Ensures that:
 * 1. Running any script in the in-app Termux sandbox requires explicit user approval.
 * 2. Any action reaching outside the sandbox (web search, phone file search/import) requires
 *    explicit user approval before running.
 * 3. If no UI listener resolves the request within the timeout (or if cancelled), it defaults
 *    to DENIED (`approved = false`).
 */
class CodingApprovalGate(
    private val autoApproveForTesting: ((CodingApprovalRequest) -> CodingApprovalDecision)? = null
) {
    private val requestMutex = Mutex()
    private val _pendingRequest = MutableStateFlow<CodingApprovalRequest?>(null)
    val pendingRequest: StateFlow<CodingApprovalRequest?> = _pendingRequest.asStateFlow()

    @Volatile
    private var activeDeferred: CompletableDeferred<CodingApprovalDecision>? = null

    /**
     * Suspends until the user approves or denies [request], or until [timeoutMs] elapses.
     */
    suspend fun requestApprovalSuspend(
        request: CodingApprovalRequest,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): CodingApprovalDecision {
        autoApproveForTesting?.let { handler ->
            return handler(request)
        }

        return requestMutex.withLock {
            val deferred = CompletableDeferred<CodingApprovalDecision>()
            activeDeferred = deferred
            _pendingRequest.value = request

            try {
                withTimeoutOrNull(timeoutMs) {
                    deferred.await()
                } ?: CodingApprovalDecision(
                    approved = false,
                    reason = "Approval request timed out."
                )
            } finally {
                _pendingRequest.value = null
                activeDeferred = null
            }
        }
    }

    /**
     * Blocking convenience wrapper for LiteRT-LM `@Tool` functions.
     */
    fun requestApprovalBlocking(
        request: CodingApprovalRequest,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): CodingApprovalDecision = runBlocking {
        requestApprovalSuspend(request, timeoutMs)
    }

    /**
     * Resolves the currently displayed approval request from the UI.
     */
    fun resolve(decision: CodingApprovalDecision) {
        activeDeferred?.complete(decision)
    }

    /**
     * Cancels any active approval request as denied.
     */
    fun cancelPending(reason: String = "Cancelled by user.") {
        activeDeferred?.complete(
            CodingApprovalDecision(approved = false, reason = reason)
        )
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 5 * 60 * 1000L // 5 minutes
    }
}

/**
 * Material 3 approval dialog for inspecting and approving/denying Coding Agent actions.
 * Can be dropped into any screen once the engine refactor is wired up.
 */
@Composable
fun CodingApprovalDialog(gate: CodingApprovalGate) {
    val request by gate.pendingRequest.collectAsState()
    val currentRequest = request ?: return

    var editedPayload by remember(currentRequest.id) {
        mutableStateOf(currentRequest.payloadPreview)
    }

    AlertDialog(
        onDismissRequest = {
            // Do not auto-dismiss on outside tap to prevent accidental denial while reading code;
            // user must explicitly tap Approve or Deny.
        },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = when (currentRequest.type) {
                        CodingApprovalType.RUN_TERMUX_SCRIPT -> MaterialTheme.colorScheme.primaryContainer
                        CodingApprovalType.WEB_SEARCH -> MaterialTheme.colorScheme.secondaryContainer
                        CodingApprovalType.INTERNAL_FILE_SEARCH,
                        CodingApprovalType.INTERNAL_FILE_IMPORT -> MaterialTheme.colorScheme.tertiaryContainer
                    }
                ) {
                    Text(
                        text = currentRequest.type.badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Text(
                    text = currentRequest.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = currentRequest.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (currentRequest.type == CodingApprovalType.RUN_TERMUX_SCRIPT) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Runs strictly inside Campfire's isolated in-app sandbox. Cannot modify phone files outside the sandbox.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "External action outside the in-app coding sandbox. Requires your explicit approval before running.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))

                if (currentRequest.isPayloadEditable) {
                    OutlinedTextField(
                        value = editedPayload,
                        onValueChange = { editedPayload = it },
                        label = { Text(currentRequest.payloadLabel) },
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        ),
                        minLines = 4,
                        maxLines = 14,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = currentRequest.payloadPreview,
                            style = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            ),
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    gate.resolve(
                        CodingApprovalDecision(
                            approved = true,
                            editedPayload = editedPayload
                        )
                    )
                }
            ) {
                Text(
                    when (currentRequest.type) {
                        CodingApprovalType.RUN_TERMUX_SCRIPT -> "Approve & Run"
                        CodingApprovalType.WEB_SEARCH -> "Approve Search"
                        CodingApprovalType.INTERNAL_FILE_SEARCH -> "Approve File Scan"
                        CodingApprovalType.INTERNAL_FILE_IMPORT -> "Approve Copy"
                    }
                )
            }
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = {
                        gate.resolve(
                            CodingApprovalDecision(
                                approved = false,
                                reason = "User denied permission."
                            )
                        )
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Deny")
                }
            }
        }
    )
}
