package com.dmgallery.campfire.assistant

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dmgallery.campfire.AlarmTools
import com.dmgallery.campfire.CalendarTools
import com.dmgallery.campfire.ContactsTools
import com.dmgallery.campfire.GatedTool
import com.dmgallery.campfire.GmailTools
import com.dmgallery.campfire.ReminderTools
import com.dmgallery.campfire.SamsungNotesTools
import com.dmgallery.campfire.SmsTools
import com.dmgallery.campfire.TurnGuard
import com.google.ai.edge.litertlm.ToolProvider
import com.google.ai.edge.litertlm.ToolSet
import com.google.ai.edge.litertlm.tool

/**
 * Single shared factory for Contacts, SMS, Email, and Phone outward-action tools used by BOTH
 * main chat (`MainActivity.newConversation`) and the side-button overlay (`OverlayAgentController`).
 *
 * Guarantees zero bypasses: every write/send/delete tool in both surfaces receives a non-null
 * [PhoneActionGate] and the active [TurnGuard].
 */
object PhoneToolsSpine {

    fun buildContactsAndPhoneToolSets(
        context: Context,
        gatedTools: Set<GatedTool>,
        turnGuard: TurnGuard,
        actionGate: PhoneActionGate,
        onSources: (String, String) -> Unit = { _, _ -> },
        onPhoneReadUsed: () -> Unit = {},
        onPermissionRequired: (List<String>) -> Unit = {},
        contactsProvider: ContactsProvider = AndroidContactsProvider(context),
        smsProvider: SmsProvider = AndroidSmsProvider(context),
        permissionChecker: PhonePermissionChecker = AndroidPhonePermissionChecker(context)
    ): List<ToolSet> {
        val toolSets = mutableListOf<ToolSet>()
        if (GatedTool.CONTACTS in gatedTools) {
            toolSets.add(
                ContactsTools(
                    context = context,
                    turnGuard = turnGuard,
                    onSources = { msg -> onSources("contacts", msg) },
                    actionGate = actionGate,
                    contactsProvider = contactsProvider,
                    permissionChecker = permissionChecker,
                    onPhoneReadUsed = onPhoneReadUsed,
                    onPermissionRequired = onPermissionRequired
                )
            )
            toolSets.add(
                SmsTools(
                    context = context,
                    turnGuard = turnGuard,
                    onSources = { msg -> onSources("sms", msg) },
                    actionGate = actionGate,
                    smsProvider = smsProvider,
                    contactsProvider = contactsProvider,
                    permissionChecker = permissionChecker,
                    onPhoneReadUsed = onPhoneReadUsed,
                    onPermissionRequired = onPermissionRequired
                )
            )
            toolSets.add(
                GmailTools(
                    context = context,
                    turnGuard = turnGuard,
                    onSources = { msg -> onSources("gmail", msg) },
                    actionGate = actionGate
                )
            )
        }
        if (GatedTool.PHONE in gatedTools) {
            toolSets.add(
                CalendarTools(
                    context = context,
                    onSources = { msg -> onSources("calendar", msg) },
                    turnGuard = turnGuard,
                    actionGate = actionGate
                )
            )
            toolSets.add(
                AlarmTools(
                    context = context,
                    turnGuard = turnGuard,
                    onSources = { msg -> onSources("alarm", msg) },
                    actionGate = actionGate
                )
            )
            toolSets.add(
                ReminderTools(
                    context = context,
                    turnGuard = turnGuard,
                    onSources = { msg -> onSources("reminder", msg) },
                    actionGate = actionGate
                )
            )
            toolSets.add(
                SamsungNotesTools(
                    context = context,
                    turnGuard = turnGuard,
                    onSources = { msg -> onSources("notes", msg) },
                    actionGate = actionGate
                )
            )
        }
        return toolSets
    }

    fun buildContactsAndPhoneToolProviders(
        context: Context,
        gatedTools: Set<GatedTool>,
        turnGuard: TurnGuard,
        actionGate: PhoneActionGate,
        onSources: (String, String) -> Unit = { _, _ -> },
        onPhoneReadUsed: () -> Unit = {},
        onPermissionRequired: (List<String>) -> Unit = {},
        contactsProvider: ContactsProvider = AndroidContactsProvider(context),
        smsProvider: SmsProvider = AndroidSmsProvider(context),
        permissionChecker: PhonePermissionChecker = AndroidPhonePermissionChecker(context)
    ): List<ToolProvider> {
        val toolSets = buildContactsAndPhoneToolSets(
            context = context,
            gatedTools = gatedTools,
            turnGuard = turnGuard,
            actionGate = actionGate,
            onSources = onSources,
            onPhoneReadUsed = onPhoneReadUsed,
            onPermissionRequired = onPermissionRequired,
            contactsProvider = contactsProvider,
            smsProvider = smsProvider,
            permissionChecker = permissionChecker
        )
        return toolSets.mapNotNull { ts ->
            try {
                tool(ts)
            } catch (_: Throwable) {
                null
            }
        }
    }
}

/**
 * Shared outward-action approval card used in both Main Chat and Side-Button Overlay.
 * Supports resolved recipient display, optional warning banner (e.g. duplicate exact name),
 * structured old -> new diff lines (for editContact), and single-tap submission guard.
 */
@Composable
fun OutwardActionApprovalCard(
    action: PendingOutwardAction,
    onApprove: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier
) {
    var submitted by remember(action.id) { mutableStateOf(false) }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (action.irreversible) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.secondaryContainer
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "Confirm Action: ${action.title}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = action.irreversibilityLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (action.irreversible) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                }
            )
            if (action.recipient.isNotBlank()) {
                val targetPrefix = when (action.kind) {
                    OutwardActionKind.SEND_SMS, OutwardActionKind.COMPOSE_EMAIL -> "To: "
                    else -> "Target: "
                }
                Text(
                    text = "$targetPrefix${action.recipient}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (!action.warning.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = action.warning,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            if (action.diffLines.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "Changes (old -> new):",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    action.diffLines.forEach { line ->
                        Text(
                            text = "• $line",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            } else if (action.content.isNotBlank()) {
                Text(
                    text = action.content,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    enabled = !submitted,
                    onClick = {
                        if (!submitted) {
                            submitted = true
                            onDecline()
                        }
                    }
                ) {
                    Text("Decline")
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    enabled = !submitted,
                    colors = if (action.irreversible) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    onClick = {
                        if (!submitted) {
                            submitted = true
                            onApprove()
                        }
                    }
                ) {
                    Text("Approve")
                }
            }
        }
    }
}

/**
 * Shared inline card prompting the user to grant missing Android Contacts/SMS runtime permissions
 * or open Android App Settings if permanently denied.
 */
@Composable
fun PhonePermissionPromptCard(
    permissions: List<String>,
    onGrant: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val labels = permissions.distinct().joinToString(", ") { PhonePermissions.friendlyName(it) }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "Phone Permission Needed",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Text(
                text = "Grant $labels so the assistant can complete that request.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Dismiss")
                }
                TextButton(onClick = onOpenSettings) {
                    Text("Settings")
                }
                Button(onClick = onGrant) {
                    Text("Grant")
                }
            }
        }
    }
}
