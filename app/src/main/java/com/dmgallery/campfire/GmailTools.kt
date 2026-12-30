package com.dmgallery.campfire

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.dmgallery.campfire.assistant.OutwardActionKind
import com.dmgallery.campfire.assistant.PhoneActionGate
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet

/**
 * Assistant toolset for interacting with Gmail and the phone's email clients.
 * Supports drafting and sending emails via Android Intent integration.
 */
class GmailTools(
    private val context: Context,
    private val turnGuard: TurnGuard? = null,
    private val onSources: (String) -> Unit = {},
    private val actionGate: PhoneActionGate? = null
) : ToolSet {

    private val tag = "GmailTools"
    private val GMAIL_PACKAGE = "com.google.android.gm"

    @Tool(description = "Compose and open an email draft in Gmail with prefilled recipient, subject, and body text for user review.")
    fun composeEmail(
        @ToolParam(description = "Recipient email address, e.g. 'friend@example.com'") recipient: String,
        @ToolParam(description = "Email subject line") subject: String,
        @ToolParam(description = "Email message body content") body: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            actionGate?.recordBlocked(
                OutwardActionKind.COMPOSE_EMAIL,
                recipient.trim(),
                "Blocked by TurnGuard (web search used in this turn)"
            )
            return "Refused: Web search was used in this turn. Composing emails based on web content requires explicit user confirmation. Ask the user if they would like to draft this email."
        }
        if (recipient.isBlank()) return "Recipient email cannot be empty."

        val openDraftAction: () -> String = {
            try {
                val mailtoUri = Uri.parse("mailto:${recipient.trim()}")
                val emailIntent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
                    putExtra(Intent.EXTRA_EMAIL, arrayOf(recipient.trim()))
                    putExtra(Intent.EXTRA_SUBJECT, subject.trim())
                    putExtra(Intent.EXTRA_TEXT, body.trim())
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }

                val pm = context.packageManager
                val isGmailInstalled = try {
                    pm.getPackageInfo(GMAIL_PACKAGE, 0)
                    true
                } catch (_: Exception) {
                    false
                }

                if (isGmailInstalled) {
                    emailIntent.setPackage(GMAIL_PACKAGE)
                    context.startActivity(emailIntent)
                    onSources("Gmail opened: draft for $recipient ('$subject')")
                    "Opened Gmail draft addressed to '$recipient' with subject '$subject'. Please review and tap send."
                } else {
                    val chooser = Intent.createChooser(emailIntent, "Send Email").apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(chooser)
                    onSources("Email app chooser opened: draft for $recipient ('$subject')")
                    "Opened email draft for '$recipient' with subject '$subject'. Please review and tap send."
                }
            } catch (t: Throwable) {
                Log.e(tag, "composeEmail error", t)
                "Could not compose email: ${t.message}"
            }
        }

        val gate = actionGate
            ?: return "Approval gate unavailable: cannot compose email without explicit user approval."

        return gate.requestApproval(
            kind = OutwardActionKind.COMPOSE_EMAIL,
            title = "Compose Email Draft",
            recipient = recipient.trim(),
            content = "Subject: ${subject.trim()}\n${body.trim()}",
            irreversible = false,
            irreversibilityLabel = "Reversible — opens email draft for review",
            execute = openDraftAction
        )
    }

    @Tool(description = "Open the Gmail application or email client to view the inbox.")
    fun openGmail(): String {
        return try {
            val pm = context.packageManager
            val launchIntent = pm.getLaunchIntentForPackage(GMAIL_PACKAGE)
            if (launchIntent != null) {
                launchIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                context.startActivity(launchIntent)
                onSources("Gmail opened")
                "Opened Gmail app."
            } else {
                val mailIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_APP_EMAIL)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(mailIntent)
                onSources("Default email app opened")
                "Opened default email app."
            }
        } catch (t: Throwable) {
            Log.e(tag, "openGmail error", t)
            "Could not open email app: ${t.message}"
        }
    }
}
