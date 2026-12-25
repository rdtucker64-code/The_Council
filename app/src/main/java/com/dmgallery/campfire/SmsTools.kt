package com.dmgallery.campfire

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.dmgallery.campfire.assistant.OutwardActionKind
import com.dmgallery.campfire.assistant.PhoneActionGate
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Assistant toolset for reading and sending text messages (SMS) and looking up contacts.
 */
class SmsTools(
    private val context: Context,
    private val turnGuard: TurnGuard? = null,
    private val onSources: (String) -> Unit = {},
    private val actionGate: PhoneActionGate? = null,
    private val hasSendSmsPermOverride: (() -> Boolean)? = null,
    private val resolvePhoneOverride: ((String) -> String?)? = null,
    private val directSendExecutor: ((number: String, message: String) -> Unit)? = null,
    private val composerLauncher: ((number: String, message: String) -> Unit)? = null
) : ToolSet {

    private val tag = "SmsTools"

    private fun hasReadSmsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    private fun hasSendSmsPermission(): Boolean =
        hasSendSmsPermOverride?.invoke()
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED)

    private fun hasReadContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    @Tool(description = "Read recent text messages (SMS) from the phone's inbox or outbox, optionally filtered by contact name or phone number.")
    fun readRecentMessages(
        @ToolParam(description = "Contact name or phone number filter, or 'all' to read all recent messages") senderFilter: String
    ): String {
        val cleanFilter = if (senderFilter.trim().equals("all", ignoreCase = true)) "" else senderFilter.trim()
        return readRecentMessages(10, cleanFilter)
    }

    fun readRecentMessages(
        count: Int,
        senderFilter: String = ""
    ): String {
        if (!hasReadSmsPermission()) {
            return "Permission to read SMS is not granted. Please grant SMS permissions in Android Settings."
        }

        return try {
            val limit = count.coerceIn(1, 20)
            val projection = arrayOf(
                Telephony.Sms._ID,
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.DATE,
                Telephony.Sms.TYPE
            )
            val sortOrder = "${Telephony.Sms.DATE} DESC LIMIT $limit"

            val selection: String?
            val selectionArgs: Array<String>?
            if (senderFilter.isNotBlank()) {
                val resolvedNumbers = if (hasReadContactsPermission()) {
                    resolveNumbersForContact(senderFilter.trim())
                } else emptyList()

                val numbersToMatch = (resolvedNumbers + senderFilter.trim()).distinct()
                val placeholders = numbersToMatch.joinToString(",") { "?" }
                selection = "${Telephony.Sms.ADDRESS} IN ($placeholders) OR ${Telephony.Sms.ADDRESS} LIKE ?"
                selectionArgs = (numbersToMatch + "%${senderFilter.trim()}%").toTypedArray()
            } else {
                selection = null
                selectionArgs = null
            }

            val messages = mutableListOf<String>()
            val formatter = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.ENGLISH)

            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)

                while (cursor.moveToNext()) {
                    val address = cursor.getString(addrIdx) ?: "Unknown"
                    val body = cursor.getString(bodyIdx) ?: ""
                    val dateMillis = cursor.getLong(dateIdx)
                    val type = cursor.getInt(typeIdx)

                    val direction = when (type) {
                        Telephony.Sms.MESSAGE_TYPE_INBOX -> "Incoming"
                        Telephony.Sms.MESSAGE_TYPE_SENT -> "Sent"
                        else -> "Message"
                    }

                    val contactName = if (hasReadContactsPermission()) {
                        lookupContactName(address) ?: address
                    } else address

                    val dateStr = Instant.ofEpochMilli(dateMillis)
                        .atZone(ZoneId.systemDefault())
                        .format(formatter)

                    messages.add("[$dateStr] $contactName ($direction): $body")
                }
            }

            if (messages.isEmpty()) {
                onSources("SMS: 0 messages found")
                return if (senderFilter.isNotBlank()) "No messages found matching '$senderFilter'." else "No recent messages found."
            }

            onSources("SMS: ${messages.size} message(s) read")
            messages.joinToString("\n---\n")
        } catch (t: Throwable) {
            Log.e(tag, "readRecentMessages error", t)
            "Could not read messages: ${t.message}"
        }
    }

    @Tool(description = "Send a text message (SMS) to a contact name or phone number. Stages for explicit user approval when an approval gate is active; otherwise opens prefilled message in default SMS app.")
    fun sendTextMessage(
        @ToolParam(description = "Contact name (e.g. 'Mom', 'Alice') or phone number (e.g. '+15551234567')") recipient: String,
        @ToolParam(description = "The text message content to send") message: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            actionGate?.recordBlocked(
                OutwardActionKind.SEND_SMS,
                recipient.trim(),
                "Blocked by TurnGuard (web search used in this turn)"
            )
            return "Refused: Web search was used in this turn. Sending text messages based on web content requires explicit user confirmation. Ask the user if they would like to send this message."
        }
        if (recipient.isBlank()) return "Recipient cannot be empty."
        if (message.isBlank()) return "Message text cannot be empty."

        return try {
            val targetNumber = resolvePhoneOverride?.invoke(recipient.trim())
                ?: resolvePhoneNumber(recipient.trim())
                ?: return "Could not find a phone number for '$recipient'. Please verify the contact name or provide the phone number directly."
            val recipientLabel = if (recipient != targetNumber) "$recipient ($targetNumber)" else targetNumber
            val canDirectSend = hasSendSmsPermission()

            val sendAction: () -> String = {
                if (canDirectSend && actionGate != null) {
                    if (directSendExecutor != null) {
                        directSendExecutor.invoke(targetNumber, message)
                    } else {
                        val smsManager: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            context.getSystemService(SmsManager::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            SmsManager.getDefault()
                        }
                        val parts = smsManager.divideMessage(message)
                        if (parts.size > 1) {
                            smsManager.sendMultipartTextMessage(targetNumber, null, parts, null, null)
                        } else {
                            smsManager.sendTextMessage(targetNumber, null, message, null, null)
                        }
                    }
                    onSources("SMS sent to $recipientLabel")
                    "Text message successfully sent to $recipientLabel: \"$message\""
                } else {
                    if (composerLauncher != null) {
                        composerLauncher.invoke(targetNumber, message)
                    } else {
                        val intent = Intent(Intent.ACTION_SENDTO).apply {
                            data = Uri.parse("smsto:$targetNumber")
                            putExtra("sms_body", message)
                            putExtra(Intent.EXTRA_TEXT, message)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        context.startActivity(intent)
                    }
                    onSources("SMS composer opened for $recipientLabel")
                    "Opened default SMS app prefilled for $recipientLabel. Please tap Send to deliver."
                }
            }

            if (actionGate != null) {
                actionGate.requestApproval(
                    kind = OutwardActionKind.SEND_SMS,
                    title = if (canDirectSend) "Send SMS" else "Open SMS Draft",
                    recipient = recipientLabel,
                    content = message,
                    irreversible = canDirectSend,
                    irreversibilityLabel = if (canDirectSend) {
                        "Irreversible — sends SMS immediately"
                    } else {
                        "Reversible — opens prefilled SMS draft"
                    },
                    execute = sendAction
                )
            } else {
                // Without an explicit approval gate (e.g. main chat), NEVER silently send via SmsManager.
                sendAction()
            }
        } catch (t: Throwable) {
            Log.e(tag, "sendTextMessage error", t)
            "Could not send message: ${t.message}"
        }
    }

    @Tool(description = "Search the device contact book for names, phone numbers, and email addresses.")
    fun searchContacts(
        @ToolParam(description = "Name or partial name to search for, e.g. 'John'") query: String
    ): String {
        if (!hasReadContactsPermission()) {
            return "Contact permission is not granted. Please enable Contacts permission in Android Settings."
        }
        if (query.isBlank()) return "Query cannot be empty."

        return try {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE
            )
            val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
            val selectionArgs = arrayOf("%${query.trim()}%")

            val results = mutableListOf<String>()
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)

                while (cursor.moveToNext() && results.size < 10) {
                    val name = cursor.getString(nameIdx) ?: "Unknown"
                    val number = cursor.getString(numIdx) ?: ""
                    val type = cursor.getInt(typeIdx)
                    val typeLabel = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                        context.resources,
                        type,
                        "Phone"
                    )
                    results.add("$name: $number ($typeLabel)")
                }
            }

            if (results.isEmpty()) {
                onSources("Contacts: 0 found")
                return "No contacts found matching '$query'."
            }

            onSources("Contacts: ${results.size} found")
            results.joinToString("\n")
        } catch (t: Throwable) {
            Log.e(tag, "searchContacts error", t)
            "Could not search contacts: ${t.message}"
        }
    }

    private fun resolvePhoneNumber(input: String): String? {
        val clean = input.replace("[^0-9+]".toRegex(), "")
        if (clean.length >= 7) return clean

        if (!hasReadContactsPermission()) return null

        val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER)
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("%$input%")

        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            null
        )?.use { cursor ->
            if (cursor.moveToNext()) {
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                return cursor.getString(numIdx)
            }
        }
        return null
    }

    private fun resolveNumbersForContact(name: String): List<String> {
        val numbers = mutableListOf<String>()
        val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER)
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("%$name%")

        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            null
        )?.use { cursor ->
            val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext()) {
                cursor.getString(numIdx)?.let { numbers.add(it) }
            }
        }
        return numbers
    }

    private fun lookupContactName(phoneNumber: String): String? {
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(phoneNumber)
        )
        val projection = arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME)
        return try {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToNext()) {
                    val idx = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                    cursor.getString(idx)
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
