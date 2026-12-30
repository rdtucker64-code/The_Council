package com.dmgallery.campfire

import android.Manifest
import android.content.Context
import android.util.Log
import com.dmgallery.campfire.assistant.AndroidContactsProvider
import com.dmgallery.campfire.assistant.AndroidPhonePermissionChecker
import com.dmgallery.campfire.assistant.AndroidSmsProvider
import com.dmgallery.campfire.assistant.ContactRecord
import com.dmgallery.campfire.assistant.ContactsProvider
import com.dmgallery.campfire.assistant.OutwardActionKind
import com.dmgallery.campfire.assistant.PhoneActionGate
import com.dmgallery.campfire.assistant.PhoneNumberNormalizer
import com.dmgallery.campfire.assistant.PhonePermissionChecker
import com.dmgallery.campfire.assistant.PhonePrivacyPolicy
import com.dmgallery.campfire.assistant.SmsProvider
import com.dmgallery.campfire.assistant.SmsRecord
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Assistant toolset for permission-gated SMS reads and approval-gated SMS writes.
 *
 * - Reads (listSms, readSms, readRecentMessages) require READ_SMS, need no approval card,
 *   cap list outputs, return snippets only in listSms, and notify [onPhoneReadUsed] so SMS
 *   bodies are never written into session notes or long-term memory.
 * - Writes (sendTextMessage, deleteSms) ALWAYS require a non-null [PhoneActionGate]. Zero silent
 *   sends, zero silent deletes, and zero unapproved composer launches.
 * - Contacts lookup feeds the sendTextMessage approval card so the user sees resolved name +
 *   normalized phone number + exact message body before approving.
 */
class SmsTools(
    private val context: Context,
    private val turnGuard: TurnGuard? = null,
    private val onSources: (String) -> Unit = {},
    private val actionGate: PhoneActionGate? = null,
    private val smsProvider: SmsProvider = AndroidSmsProvider(context),
    private val contactsProvider: ContactsProvider = AndroidContactsProvider(context),
    private val permissionChecker: PhonePermissionChecker = AndroidPhonePermissionChecker(context),
    private val onPhoneReadUsed: () -> Unit = {},
    private val onPermissionRequired: (List<String>) -> Unit = {},
    private val hasSendSmsPermOverride: (() -> Boolean)? = null,
    private val resolvePhoneOverride: ((String) -> String?)? = null,
    private val directSendExecutor: ((number: String, message: String) -> Unit)? = null,
    private val composerLauncher: ((number: String, message: String) -> Unit)? = null
) : ToolSet {

    private val tag = "SmsTools"
    private val dateFormatter = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.ENGLISH)

    private fun logError(msg: String, t: Throwable) {
        try {
            Log.e(tag, msg, t)
        } catch (_: Throwable) {
            // Unstubbed Log in pure JVM unit tests
        }
    }

    private fun hasReadSms(): Boolean = permissionChecker.hasReadSms()
    private fun hasReadContacts(): Boolean = permissionChecker.hasReadContacts()
    private fun hasSendSms(): Boolean = hasSendSmsPermOverride?.invoke() ?: permissionChecker.hasSendSms()

    private fun missingPermissionResponse(vararg permissions: String): String {
        val list = permissions.toList()
        onPermissionRequired(list)
        val joined = list.joinToString(", ")
        return "PERMISSION_REQUIRED: $joined. Grant SMS/Contacts permission in Settings > Permissions & Defaults (or tap Grant) to use this action."
    }

    @Tool(description = "List recent SMS messages with short snippets only (capped at 20). Optionally filter by contact name, phone number, or 'all'. Read-only, no approval needed.")
    fun listSms(
        @ToolParam(description = "Maximum number of SMS messages to list, between 1 and 20") limit: Int,
        @ToolParam(description = "Contact name or phone number filter, or 'all' for all recent messages") senderFilter: String
    ): String {
        if (!hasReadSms()) {
            return missingPermissionResponse(Manifest.permission.READ_SMS)
        }
        return try {
            onPhoneReadUsed()
            val capped = limit.coerceIn(1, PhonePrivacyPolicy.MAX_LIST_SMS)
            val cleanFilter = if (senderFilter.trim().equals("all", ignoreCase = true)) "" else senderFilter.trim()

            val resolvedAddresses = mutableListOf<String>()
            if (cleanFilter.isNotBlank() && !PhoneNumberNormalizer.isLikelyPhoneNumber(cleanFilter)) {
                if (!hasReadContacts()) {
                    return missingPermissionResponse(Manifest.permission.READ_CONTACTS) +
                        " (Needed to resolve contact name '$cleanFilter'; or pass a phone number directly.)"
                }
                val matches = contactsProvider.searchContacts(cleanFilter, 10)
                for (c in matches) {
                    c.phones.forEach { p ->
                        resolvedAddresses.add(p.normalizedNumber)
                        resolvedAddresses.add(p.number)
                    }
                }
                if (resolvedAddresses.isEmpty()) {
                    onSources("SMS: 0 listed")
                    return "No contact found matching '$cleanFilter' to filter SMS messages."
                }
            } else if (cleanFilter.isNotBlank()) {
                PhoneNumberNormalizer.normalize(cleanFilter)?.let { resolvedAddresses.add(it) }
                resolvedAddresses.add(cleanFilter)
            }

            val records = smsProvider.listMessages(
                limit = capped,
                addresses = resolvedAddresses.distinct(),
                rawFilter = cleanFilter
            ).take(capped)

            if (records.isEmpty()) {
                onSources("SMS: 0 listed")
                return if (cleanFilter.isNotBlank()) {
                    "No SMS messages found matching '$cleanFilter'."
                } else {
                    "No recent SMS messages found."
                }
            }

            onSources("SMS: ${records.size} listed")
            buildString {
                append("Recent SMS (showing ${records.size}, snippets only — call readSms(messageId) for full body):\n")
                for (msg in records) {
                    val senderLabel = formatSenderLabel(msg.address, msg.normalizedAddress)
                    val direction = if (msg.isIncoming) "Incoming" else "Sent"
                    val dateStr = formatDate(msg.dateMillis)
                    val snippet = PhonePrivacyPolicy.formatSmsSnippet(msg.body)
                    append("- [SMS ID: ${msg.id}] [$dateStr] $senderLabel ($direction): $snippet\n")
                }
            }.trimEnd()
        } catch (t: Throwable) {
            logError("listSms error", t)
            "Could not list SMS messages: ${t.message}"
        }
    }

    @Tool(description = "Read the full body of one SMS message by its numeric SMS ID (from listSms). Read-only, no approval needed.")
    fun readSms(
        @ToolParam(description = "The SMS message ID returned by listSms, e.g. '104'") messageId: String
    ): String {
        if (!hasReadSms()) {
            return missingPermissionResponse(Manifest.permission.READ_SMS)
        }
        val cleanId = messageId.trim()
        if (cleanId.isBlank()) return "SMS message ID cannot be empty."
        return try {
            onPhoneReadUsed()
            val msg = smsProvider.getMessageById(cleanId)
                ?: return "No SMS message found with ID '$cleanId'."
            val senderLabel = formatSenderLabel(msg.address, msg.normalizedAddress)
            val direction = if (msg.isIncoming) "Incoming" else "Sent"
            val dateStr = formatDate(msg.dateMillis)
            onSources("SMS: 1 read")
            buildString {
                append("SMS [ID: ${msg.id}]\n")
                append("From/To: $senderLabel ($direction)\n")
                append("Date: $dateStr\n")
                append("Body:\n${msg.body}")
            }
        } catch (t: Throwable) {
            logError("readSms error", t)
            "Could not read SMS message: ${t.message}"
        }
    }

    @Tool(description = "Read recent text message snippets (alias for listSms with limit 10). Read-only, no approval needed.")
    fun readRecentMessages(
        @ToolParam(description = "Contact name or phone number filter, or 'all' to read all recent messages") senderFilter: String
    ): String = listSms(10, senderFilter)

    @Tool(description = "Send a text message (SMS) to a contact name or phone number. Always stages an explicit approval card showing resolved name, normalized number, and exact body.")
    fun sendTextMessage(
        @ToolParam(description = "Contact name (e.g. 'Mom', 'Alice') or phone number (e.g. '+15551234567')") recipient: String,
        @ToolParam(description = "The exact text message body to send") message: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            actionGate?.recordBlocked(
                OutwardActionKind.SEND_SMS,
                recipient.trim(),
                "Blocked by TurnGuard (web search used in this turn)"
            )
            return "Refused: Web search was used in this turn. Sending text messages based on web content requires explicit user confirmation. Ask the user if they would like to send this message."
        }
        val cleanRecipient = recipient.trim()
        val cleanBody = message.trim()
        if (cleanRecipient.isBlank()) return "Recipient cannot be empty."
        if (cleanBody.isBlank()) return "Message text cannot be empty."

        val gate = actionGate
            ?: return "Approval gate unavailable: cannot send SMS without explicit user approval."

        return try {
            val resolved = resolveRecipientForSms(cleanRecipient)
            when (resolved) {
                is RecipientResolution.Error -> return resolved.message
                is RecipientResolution.Resolved -> {
                    val targetNumber = resolved.normalizedNumber
                    val recipientLabel = if (!resolved.displayName.isNullOrBlank()) {
                        "${resolved.displayName} ($targetNumber)"
                    } else {
                        targetNumber
                    }

                    val canDirectSend = hasSendSms()
                    if (!canDirectSend) {
                        onPermissionRequired(listOf(Manifest.permission.SEND_SMS))
                    }

                    val sendAction: () -> String = {
                        if (canDirectSend) {
                            if (directSendExecutor != null) {
                                directSendExecutor.invoke(targetNumber, cleanBody)
                            } else {
                                smsProvider.sendSms(targetNumber, cleanBody)
                            }
                            onSources("SMS sent to $recipientLabel")
                            "Text message successfully sent to $recipientLabel: \"$cleanBody\""
                        } else {
                            if (composerLauncher != null) {
                                composerLauncher.invoke(targetNumber, cleanBody)
                            } else {
                                smsProvider.openSmsDraft(targetNumber, cleanBody)
                            }
                            onSources("SMS draft opened for $recipientLabel")
                            "Opened default SMS app prefilled for $recipientLabel (SEND_SMS permission not granted — tap Send in your SMS app to deliver)."
                        }
                    }

                    gate.requestApproval(
                        kind = OutwardActionKind.SEND_SMS,
                        title = if (canDirectSend) "Send SMS" else "Open SMS Draft",
                        recipient = recipientLabel,
                        content = cleanBody,
                        irreversible = canDirectSend,
                        irreversibilityLabel = if (canDirectSend) {
                            "Irreversible — sends SMS immediately"
                        } else {
                            "Reversible — SEND_SMS permission not granted; opens prefilled SMS draft"
                        },
                        warning = if (canDirectSend) null else {
                            "SEND_SMS permission is not granted. Approving opens your default SMS app with this draft — nothing is sent automatically."
                        },
                        execute = sendAction
                    )
                }
            }
        } catch (t: Throwable) {
            logError("sendTextMessage error", t)
            "Could not prepare SMS: ${t.message}"
        }
    }

    @Tool(description = "Delete an SMS message by ID or sender filter. Note: Android restricts SMS deletion to the default SMS app; when not default, this stages an approval card to open the SMS thread so the user can delete it there.")
    fun deleteSms(
        @ToolParam(description = "SMS message ID (from listSms) or contact name / phone number of the thread to open") messageIdOrFilter: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            actionGate?.recordBlocked(
                OutwardActionKind.DELETE_SMS,
                messageIdOrFilter.trim(),
                "Blocked by TurnGuard (web search used in this turn)"
            )
            return "Refused: Web search was used in this turn. Deleting SMS messages based on web content requires explicit user confirmation."
        }
        val gate = actionGate
            ?: return "Approval gate unavailable: cannot delete or open SMS for deletion without explicit user approval."

        if (!hasReadSms()) {
            return missingPermissionResponse(Manifest.permission.READ_SMS)
        }

        val query = messageIdOrFilter.trim()
        if (query.isBlank()) return "Specify the SMS message ID, contact name, or phone number."

        return try {
            val targetMessage = findTargetSms(query)
            if (!permissionChecker.isDefaultSmsApp()) {
                val targetNumber = targetMessage?.normalizedAddress
                    ?: targetMessage?.address
                    ?: (resolvePhoneOverride?.invoke(query)
                        ?: PhoneNumberNormalizer.normalize(query)
                        ?: if (hasReadContacts()) {
                            contactsProvider.searchContacts(query, 2).singleOrNull()?.primaryPhone?.normalizedNumber
                        } else null)
                    ?: ""

                val targetLabel = when {
                    targetMessage != null -> formatSenderLabel(targetMessage.address, targetMessage.normalizedAddress)
                    targetNumber.isNotBlank() -> formatSenderLabel(targetNumber, PhoneNumberNormalizer.normalize(targetNumber))
                    else -> query
                }

                val targetDetail = if (targetMessage != null) {
                    val snippet = PhonePrivacyPolicy.formatSmsSnippet(targetMessage.body)
                    "Android only allows the default SMS app to delete text messages.\n" +
                        "Approving opens this thread in your SMS app so you can delete it there.\n" +
                        "Message [ID: ${targetMessage.id}] (${formatDate(targetMessage.dateMillis)}): $snippet"
                } else {
                    "Android only allows the default SMS app to delete text messages.\n" +
                        "Approving opens the conversation for $targetLabel in your SMS app so you can delete it there."
                }

                val approvalMsg = gate.requestApproval(
                    kind = OutwardActionKind.OPEN_SMS_THREAD,
                    title = "Open SMS Thread to Delete",
                    recipient = targetLabel,
                    content = targetDetail,
                    irreversible = false,
                    irreversibilityLabel = "Reversible — opens your default SMS app (does not delete automatically)",
                    warning = "Android restricts deleting SMS to the default SMS app. The Council cannot delete texts directly.",
                    execute = {
                        smsProvider.openSmsThread(targetNumber)
                        onSources("Opened SMS thread for $targetLabel")
                        "Opened the conversation with $targetLabel in your default SMS app so you can delete the message there."
                    }
                )
                return "ANDROID_LIMITATION: Android restricts deleting SMS messages to the phone's default SMS app, so I cannot delete texts directly. $approvalMsg"
            }

            // Default SMS app path (rare/testable): still requires explicit irreversible approval card
            val msg = targetMessage
                ?: return "No SMS message found matching '$query'."
            val senderLabel = formatSenderLabel(msg.address, msg.normalizedAddress)
            val dateStr = formatDate(msg.dateMillis)
            gate.requestApproval(
                kind = OutwardActionKind.DELETE_SMS,
                title = "Delete SMS",
                recipient = senderLabel,
                content = "[$dateStr] ${msg.body}",
                irreversible = true,
                irreversibilityLabel = "Irreversible — permanently deletes this SMS message",
                execute = {
                    val ok = smsProvider.deleteSms(msg.id)
                    if (ok) {
                        onSources("SMS deleted: ID ${msg.id}")
                        "Deleted SMS [ID: ${msg.id}] from $senderLabel."
                    } else {
                        "Could not delete SMS [ID: ${msg.id}]. Android may restrict SMS deletion to the default SMS app."
                    }
                }
            )
        } catch (t: Throwable) {
            logError("deleteSms error", t)
            "Could not prepare SMS deletion: ${t.message}"
        }
    }

    private sealed class RecipientResolution {
        data class Resolved(val displayName: String?, val normalizedNumber: String) : RecipientResolution()
        data class Error(val message: String) : RecipientResolution()
    }

    private fun resolveRecipientForSms(rawRecipient: String): RecipientResolution {
        // Explicit test override
        resolvePhoneOverride?.let { override ->
            val rawResolved = override.invoke(rawRecipient)
                ?: return RecipientResolution.Error(
                    "Could not find a phone number for '$rawRecipient'. Please verify the contact name or provide the phone number directly."
                )
            val norm = PhoneNumberNormalizer.normalize(rawResolved) ?: rawResolved
            val display = if (rawRecipient != rawResolved && rawRecipient != norm) rawRecipient else null
            return RecipientResolution.Resolved(display, norm)
        }

        // Direct phone number input
        if (PhoneNumberNormalizer.isLikelyPhoneNumber(rawRecipient)) {
            val normalized = PhoneNumberNormalizer.normalize(rawRecipient)
                ?: return RecipientResolution.Error("Invalid phone number '$rawRecipient'.")
            val contactName = if (hasReadContacts()) {
                contactsProvider.findByNormalizedNumber(normalized).firstOrNull()?.displayName
            } else null
            return RecipientResolution.Resolved(contactName, normalized)
        }

        // Contact name input -> requires READ_CONTACTS
        if (!hasReadContacts()) {
            return RecipientResolution.Error(
                missingPermissionResponse(Manifest.permission.READ_CONTACTS) +
                    " (Needed to look up '$rawRecipient' in Contacts; or provide a phone number directly.)"
            )
        }

        val exact = contactsProvider.findByExactName(rawRecipient)
        val matches: List<ContactRecord> = if (exact.isNotEmpty()) {
            exact
        } else {
            contactsProvider.searchContacts(rawRecipient, 10)
        }

        val withPhones = matches.filter { it.primaryPhone != null }
        if (withPhones.isEmpty()) {
            return RecipientResolution.Error(
                "Could not find a contact with a phone number matching '$rawRecipient'. Please verify the name or provide the number directly."
            )
        }
        if (withPhones.size > 1) {
            val options = withPhones.joinToString("\n") { c ->
                "- [ID: ${c.id}] ${c.displayName} (${c.primaryPhone!!.normalizedNumber}, ${c.primaryPhone!!.label})"
            }
            return RecipientResolution.Error(
                "Multiple contacts match '$rawRecipient'. Ask the user which one to text:\n$options"
            )
        }

        val contact = withPhones.first()
        val phone = contact.primaryPhone!!
        return RecipientResolution.Resolved(contact.displayName, phone.normalizedNumber)
    }

    private fun findTargetSms(query: String): SmsRecord? {
        smsProvider.getMessageById(query)?.let { return it }
        val addresses = mutableListOf<String>()
        if (PhoneNumberNormalizer.isLikelyPhoneNumber(query)) {
            PhoneNumberNormalizer.normalize(query)?.let { addresses.add(it) }
            addresses.add(query)
        } else if (hasReadContacts()) {
            contactsProvider.searchContacts(query, 5).forEach { c ->
                c.phones.forEach { p ->
                    addresses.add(p.normalizedNumber)
                    addresses.add(p.number)
                }
            }
        }
        return smsProvider.listMessages(limit = 1, addresses = addresses.distinct(), rawFilter = query)
            .firstOrNull()
    }

    private fun formatSenderLabel(rawAddress: String, normalizedAddress: String?): String {
        val norm = normalizedAddress ?: PhoneNumberNormalizer.normalize(rawAddress)
        if (norm != null && hasReadContacts()) {
            val contact = contactsProvider.findByNormalizedNumber(norm).firstOrNull()
            if (contact != null) {
                return "${contact.displayName} ($norm)"
            }
        }
        return norm ?: rawAddress
    }

    private fun formatDate(dateMillis: Long): String {
        return try {
            Instant.ofEpochMilli(dateMillis)
                .atZone(ZoneId.systemDefault())
                .format(dateFormatter)
        } catch (_: Throwable) {
            dateMillis.toString()
        }
    }
}
