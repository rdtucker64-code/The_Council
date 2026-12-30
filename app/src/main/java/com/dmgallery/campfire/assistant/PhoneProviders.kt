package com.dmgallery.campfire.assistant

import android.Manifest
import android.content.ContentProviderOperation
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.dmgallery.campfire.MainActivity
import com.dmgallery.campfire.MessageEntity
import java.util.Locale

data class ContactPhone(
    val number: String,
    val normalizedNumber: String,
    val label: String
)

data class ContactRecord(
    val id: String,
    val displayName: String,
    val phones: List<ContactPhone>,
    val emails: List<String> = emptyList(),
    val notes: String = ""
) {
    val primaryPhone: ContactPhone? get() = phones.firstOrNull()
}

data class ContactCreateRequest(
    val name: String,
    val number: String,
    val normalizedNumber: String,
    val label: String,
    val notes: String
)

data class ContactUpdateRequest(
    val contactId: String,
    val newName: String,
    val newNumber: String,
    val newNormalizedNumber: String,
    val newLabel: String,
    val newNotes: String
)

data class SmsRecord(
    val id: String,
    val address: String,
    val normalizedAddress: String?,
    val body: String,
    val dateMillis: Long,
    val isIncoming: Boolean
)

data class PhoneCapabilitySnapshot(
    val contactsToggleOn: Boolean,
    val phoneToolsToggleOn: Boolean,
    val hasReadContacts: Boolean,
    val hasWriteContacts: Boolean,
    val hasReadSms: Boolean,
    val hasSendSms: Boolean,
    val isDefaultSmsApp: Boolean = false
) {
    fun missingContactsAndSmsPermissions(): List<String> = buildList {
        if (!hasReadContacts) add("READ_CONTACTS")
        if (!hasWriteContacts) add("WRITE_CONTACTS")
        if (!hasReadSms) add("READ_SMS")
        if (!hasSendSms) add("SEND_SMS")
    }
}

/**
 * Pure phone-number validation, normalization, and label canonicalization.
 * Ensures the model only proposes structured fields while code validates and formats them.
 */
object PhoneNumberNormalizer {
    private val ALLOWED_CHARS_REGEX = Regex("""^[+\d\s().-]+$""")

    fun normalize(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        if (!ALLOWED_CHARS_REGEX.matches(trimmed)) return null
        val plusCount = trimmed.count { it == '+' }
        if (plusCount > 1 || (plusCount == 1 && !trimmed.startsWith('+'))) return null

        val hasPlus = trimmed.startsWith('+')
        val digits = trimmed.filter { it.isDigit() }
        if (digits.length !in 7..15) return null

        return when {
            hasPlus -> "+$digits"
            digits.length == 10 -> "+1$digits"
            digits.length == 11 && digits.startsWith("1") -> "+$digits"
            digits.length == 7 -> digits
            else -> "+$digits"
        }
    }

    fun isLikelyPhoneNumber(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return false
        if (trimmed.any { it.isLetter() }) return false
        return normalize(trimmed) != null
    }

    fun normalizeLabel(raw: String): String {
        val clean = raw.trim()
        if (clean.isBlank()) return "Mobile"
        return when (clean.lowercase(Locale.ROOT)) {
            "mobile", "cell", "cellphone", "cell phone" -> "Mobile"
            "home", "house" -> "Home"
            "work", "office", "business" -> "Work"
            "main" -> "Main"
            "other" -> "Other"
            else -> clean.replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString()
            }.take(24)
        }
    }

    fun toAndroidPhoneType(label: String): Int = when (normalizeLabel(label).lowercase(Locale.ROOT)) {
        "mobile" -> ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
        "home" -> ContactsContract.CommonDataKinds.Phone.TYPE_HOME
        "work" -> ContactsContract.CommonDataKinds.Phone.TYPE_WORK
        "main" -> ContactsContract.CommonDataKinds.Phone.TYPE_MAIN
        "other" -> ContactsContract.CommonDataKinds.Phone.TYPE_OTHER
        else -> ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM
    }
}

/**
 * Privacy guardrails for phone-read tools:
 * - Capped list sizes and short single-line SMS snippets in listSms.
 * - Suppresses session-notes and long-term KB memory scribes on phone-read turns.
 * - Redacts historical assistant turns that read contacts/SMS before memory curation.
 */
object PhonePrivacyPolicy {
    const val MAX_LIST_CONTACTS = 25
    const val MAX_LIST_SMS = 20
    const val MAX_SMS_SNIPPET_CHARS = 80
    const val PHONE_READ_STATS_TAG = "[Phone read — excluded from memory]"

    fun formatSmsSnippet(body: String, maxChars: Int = MAX_SMS_SNIPPET_CHARS): String {
        val singleLine = body.replace(Regex("""[\r\n\t]+"""), " ")
            .replace(Regex(""" {2,}"""), " ")
            .trim()
        if (singleLine.length <= maxChars) return singleLine
        val cut = (maxChars - 1).coerceAtLeast(1)
        return singleLine.take(cut).trimEnd() + "…"
    }

    fun shouldSuppressMemoryScribe(turnUsedPhoneReadTools: Boolean): Boolean = turnUsedPhoneReadTools

    fun isPhoneReadStats(stats: String): Boolean {
        if (stats.isBlank()) return false
        return stats.contains(PHONE_READ_STATS_TAG) ||
            stats.contains("Contacts:") ||
            stats.contains("SMS:")
    }

    fun sanitizeMessagesForMemoryScribe(messages: List<MessageEntity>): List<MessageEntity> {
        return messages.filterNot { msg ->
            !msg.fromUser && isPhoneReadStats(msg.stats)
        }
    }
}

/**
 * Permission-request intent helpers for Contacts & SMS runtime prompts (both main chat and overlay).
 */
object PhonePermissions {
    const val ACTION_REQUEST_PHONE_PERMISSIONS = "request_phone_permissions"
    const val EXTRA_PERMISSIONS = "extra_phone_permissions"

    val CONTACTS_PERMISSIONS = arrayOf(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS
    )

    val SMS_PERMISSIONS = arrayOf(
        Manifest.permission.READ_SMS,
        Manifest.permission.SEND_SMS
    )

    private val KNOWN_PERMISSIONS = setOf(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
        Manifest.permission.READ_SMS,
        Manifest.permission.SEND_SMS
    )

    fun buildRequestPermissionsIntent(context: Context, permissions: Array<String>): Intent {
        return Intent(context, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            putExtra(EstimatorAgentTools.EXTRA_AGENT_ACTION, ACTION_REQUEST_PHONE_PERMISSIONS)
            putExtra(EXTRA_PERMISSIONS, permissions)
        }
    }

    fun buildAppSettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun friendlyName(permission: String): String = when (permission) {
        Manifest.permission.READ_CONTACTS -> "Read Contacts (READ_CONTACTS)"
        Manifest.permission.WRITE_CONTACTS -> "Write Contacts (WRITE_CONTACTS)"
        Manifest.permission.READ_SMS -> "Read SMS (READ_SMS)"
        Manifest.permission.SEND_SMS -> "Send SMS (SEND_SMS)"
        else -> permission.substringAfterLast('.')
    }

    fun parseRequiredPermissions(toolResponse: String): List<String> {
        if (!toolResponse.contains("PERMISSION_REQUIRED:")) return emptyList()
        return KNOWN_PERMISSIONS.filter { toolResponse.contains(it) }
    }
}

interface PhonePermissionChecker {
    fun hasReadContacts(): Boolean
    fun hasWriteContacts(): Boolean
    fun hasReadSms(): Boolean
    fun hasSendSms(): Boolean
    fun isDefaultSmsApp(): Boolean

    fun snapshot(contactsToggleOn: Boolean, phoneToolsToggleOn: Boolean): PhoneCapabilitySnapshot =
        PhoneCapabilitySnapshot(
            contactsToggleOn = contactsToggleOn,
            phoneToolsToggleOn = phoneToolsToggleOn,
            hasReadContacts = hasReadContacts(),
            hasWriteContacts = hasWriteContacts(),
            hasReadSms = hasReadSms(),
            hasSendSms = hasSendSms(),
            isDefaultSmsApp = isDefaultSmsApp()
        )
}

class AndroidPhonePermissionChecker(
    private val context: Context
) : PhonePermissionChecker {
    private fun granted(permission: String): Boolean = try {
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    override fun hasReadContacts(): Boolean = granted(Manifest.permission.READ_CONTACTS)
    override fun hasWriteContacts(): Boolean = granted(Manifest.permission.WRITE_CONTACTS)
    override fun hasReadSms(): Boolean = granted(Manifest.permission.READ_SMS)
    override fun hasSendSms(): Boolean = granted(Manifest.permission.SEND_SMS)

    override fun isDefaultSmsApp(): Boolean = try {
        val defaultPkg = Telephony.Sms.getDefaultSmsPackage(context)
        !defaultPkg.isNullOrBlank() && defaultPkg == context.packageName
    } catch (_: Throwable) {
        false
    }
}

interface ContactsProvider {
    fun listContacts(limit: Int): List<ContactRecord>
    fun searchContacts(query: String, limit: Int): List<ContactRecord>
    fun getContactById(contactId: String): ContactRecord?
    fun findByNormalizedNumber(normalizedNumber: String): List<ContactRecord>
    fun findByExactName(name: String): List<ContactRecord>
    fun insertContact(request: ContactCreateRequest): ContactRecord
    fun updateContact(existing: ContactRecord, request: ContactUpdateRequest): ContactRecord
    fun deleteContact(contactId: String): Boolean
}

interface SmsProvider {
    fun listMessages(limit: Int, addresses: List<String>, rawFilter: String): List<SmsRecord>
    fun getMessageById(messageId: String): SmsRecord?
    fun sendSms(normalizedNumber: String, message: String)
    fun openSmsDraft(normalizedNumber: String, message: String)
    fun openSmsThread(normalizedNumber: String)
    fun deleteSms(messageId: String): Boolean
}

class AndroidContactsProvider(
    private val context: Context
) : ContactsProvider {

    override fun listContacts(limit: Int): List<ContactRecord> {
        val capped = limit.coerceIn(1, PhonePrivacyPolicy.MAX_LIST_CONTACTS)
        val ids = mutableListOf<String>()
        context.contentResolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID),
            null,
            null,
            "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} ASC"
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(ContactsContract.Contacts._ID)
            while (cursor.moveToNext() && ids.size < capped) {
                if (idIdx >= 0) {
                    cursor.getString(idIdx)?.takeIf { it.isNotBlank() }?.let { ids.add(it) }
                }
            }
        }
        return ids.mapNotNull { getContactById(it) }
    }

    override fun searchContacts(query: String, limit: Int): List<ContactRecord> {
        val clean = query.trim()
        if (clean.isBlank()) return emptyList()
        val capped = limit.coerceIn(1, PhonePrivacyPolicy.MAX_LIST_CONTACTS)
        val matchedIds = LinkedHashSet<String>()

        // 1. Match by display name
        context.contentResolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID),
            "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} LIKE ?",
            arrayOf("%$clean%"),
            "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} ASC"
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(ContactsContract.Contacts._ID)
            while (cursor.moveToNext() && matchedIds.size < capped) {
                if (idIdx >= 0) {
                    cursor.getString(idIdx)?.takeIf { it.isNotBlank() }?.let { matchedIds.add(it) }
                }
            }
        }

        // 2. Also match by phone number when query contains digits
        if (clean.any { it.isDigit() } && matchedIds.size < capped) {
            val digits = clean.filter { it.isDigit() }
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext() && matchedIds.size < capped) {
                    val cid = if (idIdx >= 0) cursor.getString(idIdx) else null
                    val rawNum = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                    val numDigits = rawNum.filter { it.isDigit() }
                    if (!cid.isNullOrBlank() && digits.isNotBlank() && numDigits.contains(digits)) {
                        matchedIds.add(cid)
                    }
                }
            }
        }

        return matchedIds.take(capped).mapNotNull { getContactById(it) }
    }

    override fun getContactById(contactId: String): ContactRecord? {
        val cleanId = contactId.trim()
        if (cleanId.isBlank()) return null

        var displayName: String? = null
        context.contentResolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
            "${ContactsContract.Contacts._ID} = ?",
            arrayOf(cleanId),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                if (idx >= 0) displayName = cursor.getString(idx)
            }
        }
        val resolvedName = displayName?.trim()?.takeIf { it.isNotBlank() } ?: return null

        val phones = mutableListOf<ContactPhone>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE,
                ContactsContract.CommonDataKinds.Phone.LABEL
            ),
            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
            arrayOf(cleanId),
            null
        )?.use { cursor ->
            val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
            val customLabelIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)
            while (cursor.moveToNext()) {
                val num = if (numIdx >= 0) cursor.getString(numIdx)?.trim().orEmpty() else ""
                if (num.isBlank()) continue
                val type = if (typeIdx >= 0) cursor.getInt(typeIdx) else ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                val custom = if (customLabelIdx >= 0) cursor.getString(customLabelIdx) else null
                val label = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                    context.resources,
                    type,
                    custom ?: "Phone"
                ).toString()
                val normalized = PhoneNumberNormalizer.normalize(num) ?: num
                if (phones.none { it.normalizedNumber == normalized }) {
                    phones.add(ContactPhone(num, normalized, label))
                }
            }
        }

        val emails = mutableListOf<String>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Email.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS),
            "${ContactsContract.CommonDataKinds.Email.CONTACT_ID} = ?",
            arrayOf(cleanId),
            null
        )?.use { cursor ->
            val idx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.ADDRESS)
            while (cursor.moveToNext()) {
                val addr = if (idx >= 0) cursor.getString(idx)?.trim().orEmpty() else ""
                if (addr.isNotBlank() && addr !in emails) emails.add(addr)
            }
        }

        var notes = ""
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Note.NOTE),
            "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(cleanId, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Note.NOTE)
                if (idx >= 0) notes = cursor.getString(idx)?.trim().orEmpty()
            }
        }

        return ContactRecord(
            id = cleanId,
            displayName = resolvedName,
            phones = phones,
            emails = emails,
            notes = notes
        )
    }

    override fun findByNormalizedNumber(normalizedNumber: String): List<ContactRecord> {
        val target = PhoneNumberNormalizer.normalize(normalizedNumber) ?: return emptyList()
        val matchedIds = LinkedHashSet<String>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            null,
            null,
            null
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
            val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext()) {
                val cid = if (idIdx >= 0) cursor.getString(idIdx) else null
                val rawNum = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                if (!cid.isNullOrBlank() && PhoneNumberNormalizer.normalize(rawNum) == target) {
                    matchedIds.add(cid)
                }
            }
        }
        return matchedIds.mapNotNull { getContactById(it) }
    }

    override fun findByExactName(name: String): List<ContactRecord> {
        val target = name.trim()
        if (target.isBlank()) return emptyList()
        val matchedIds = LinkedHashSet<String>()
        context.contentResolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(
                ContactsContract.Contacts._ID,
                ContactsContract.Contacts.DISPLAY_NAME_PRIMARY
            ),
            "LOWER(${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY}) = LOWER(?)",
            arrayOf(target),
            null
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(ContactsContract.Contacts._ID)
            while (cursor.moveToNext()) {
                if (idIdx >= 0) {
                    cursor.getString(idIdx)?.takeIf { it.isNotBlank() }?.let { matchedIds.add(it) }
                }
            }
        }
        return matchedIds.mapNotNull { getContactById(it) }
    }

    override fun insertContact(request: ContactCreateRequest): ContactRecord {
        val ops = ArrayList<ContentProviderOperation>()
        ops.add(
            ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                .build()
        )
        ops.add(
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
                )
                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, request.name)
                .build()
        )
        val phoneType = PhoneNumberNormalizer.toAndroidPhoneType(request.label)
        val phoneBuilder = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
            .withValue(
                ContactsContract.Data.MIMETYPE,
                ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
            )
            .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, request.normalizedNumber)
            .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, phoneType)
        if (phoneType == ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM) {
            phoneBuilder.withValue(ContactsContract.CommonDataKinds.Phone.LABEL, request.label)
        }
        ops.add(phoneBuilder.build())

        if (request.notes.isNotBlank()) {
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE
                    )
                    .withValue(ContactsContract.CommonDataKinds.Note.NOTE, request.notes)
                    .build()
            )
        }

        val results = context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
        val rawId = results.firstOrNull()?.uri?.lastPathSegment
        var contactId = rawId ?: ""
        if (!rawId.isNullOrBlank()) {
            context.contentResolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts.CONTACT_ID),
                "${ContactsContract.RawContacts._ID} = ?",
                arrayOf(rawId),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(ContactsContract.RawContacts.CONTACT_ID)
                    if (idx >= 0) contactId = cursor.getString(idx) ?: contactId
                }
            }
        }
        return ContactRecord(
            id = contactId,
            displayName = request.name,
            phones = listOf(ContactPhone(request.normalizedNumber, request.normalizedNumber, request.label)),
            notes = request.notes
        )
    }

    override fun updateContact(existing: ContactRecord, request: ContactUpdateRequest): ContactRecord {
        val rawContactId = findRawContactId(existing.id)
            ?: throw IllegalStateException("Could not locate raw contact record for ID ${existing.id}.")

        val ops = ArrayList<ContentProviderOperation>()

        // Name
        if (request.newName != existing.displayName) {
            ops.add(
                ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                    .withSelection(
                        "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                        arrayOf(rawContactId, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    )
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, request.newName)
                    .build()
            )
        }

        // Primary phone / label
        val oldPhone = existing.primaryPhone
        val phoneChanged = oldPhone == null ||
            request.newNormalizedNumber != oldPhone.normalizedNumber ||
            !request.newLabel.equals(oldPhone.label, ignoreCase = true)
        if (phoneChanged) {
            val phoneType = PhoneNumberNormalizer.toAndroidPhoneType(request.newLabel)
            val primaryPhoneDataId = findFirstDataRowId(rawContactId, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
            if (primaryPhoneDataId != null) {
                val b = ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                    .withSelection("${ContactsContract.Data._ID} = ?", arrayOf(primaryPhoneDataId))
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, request.newNormalizedNumber)
                    .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, phoneType)
                if (phoneType == ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM) {
                    b.withValue(ContactsContract.CommonDataKinds.Phone.LABEL, request.newLabel)
                }
                ops.add(b.build())
            } else {
                val b = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId.toLong())
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, request.newNormalizedNumber)
                    .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, phoneType)
                if (phoneType == ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM) {
                    b.withValue(ContactsContract.CommonDataKinds.Phone.LABEL, request.newLabel)
                }
                ops.add(b.build())
            }
        }

        // Notes
        if (request.newNotes != existing.notes) {
            val noteRowId = findFirstDataRowId(rawContactId, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
            if (noteRowId != null) {
                ops.add(
                    ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                        .withSelection("${ContactsContract.Data._ID} = ?", arrayOf(noteRowId))
                        .withValue(ContactsContract.CommonDataKinds.Note.NOTE, request.newNotes)
                        .build()
                )
            } else {
                ops.add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId.toLong())
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Note.NOTE, request.newNotes)
                        .build()
                )
            }
        }

        if (ops.isNotEmpty()) {
            context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
        }
        return getContactById(existing.id) ?: existing.copy(
            displayName = request.newName,
            phones = listOf(ContactPhone(request.newNormalizedNumber, request.newNormalizedNumber, request.newLabel)) +
                existing.phones.drop(1),
            notes = request.newNotes
        )
    }

    override fun deleteContact(contactId: String): Boolean {
        val deleted = context.contentResolver.delete(
            ContactsContract.RawContacts.CONTENT_URI,
            "${ContactsContract.RawContacts.CONTACT_ID} = ?",
            arrayOf(contactId.trim())
        )
        return deleted > 0
    }

    private fun findRawContactId(contactId: String): String? {
        context.contentResolver.query(
            ContactsContract.RawContacts.CONTENT_URI,
            arrayOf(ContactsContract.RawContacts._ID),
            "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
            arrayOf(contactId.trim()),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(ContactsContract.RawContacts._ID)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return null
    }

    private fun findFirstDataRowId(rawContactId: String, mimeType: String): String? {
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data._ID),
            "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(rawContactId, mimeType),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(ContactsContract.Data._ID)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return null
    }
}

class AndroidSmsProvider(
    private val context: Context
) : SmsProvider {

    override fun listMessages(limit: Int, addresses: List<String>, rawFilter: String): List<SmsRecord> {
        val capped = limit.coerceIn(1, PhonePrivacyPolicy.MAX_LIST_SMS)
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE
        )
        val sortOrder = "${Telephony.Sms.DATE} DESC"

        val normalizedTargets = addresses.mapNotNull { PhoneNumberNormalizer.normalize(it) }.toSet()
        val filterClean = rawFilter.trim()
        val filterNorm = PhoneNumberNormalizer.normalize(filterClean)

        val out = mutableListOf<SmsRecord>()
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            projection,
            null,
            null,
            sortOrder
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(Telephony.Sms._ID)
            val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
            val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
            val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
            val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)

            while (cursor.moveToNext() && out.size < capped) {
                val id = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else ""
                val address = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty().ifBlank { "Unknown" } else "Unknown"
                val normAddr = PhoneNumberNormalizer.normalize(address)
                val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else ""
                val dateMillis = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                val type = if (typeIdx >= 0) cursor.getInt(typeIdx) else Telephony.Sms.MESSAGE_TYPE_INBOX

                val matches = when {
                    addresses.isEmpty() && filterClean.isBlank() -> true
                    normAddr != null && normAddr in normalizedTargets -> true
                    addresses.any { it.equals(address, ignoreCase = true) } -> true
                    filterNorm != null && normAddr == filterNorm -> true
                    filterClean.isNotBlank() && address.contains(filterClean, ignoreCase = true) -> true
                    else -> false
                }
                if (matches) {
                    out.add(
                        SmsRecord(
                            id = id,
                            address = address,
                            normalizedAddress = normAddr,
                            body = body,
                            dateMillis = dateMillis,
                            isIncoming = type == Telephony.Sms.MESSAGE_TYPE_INBOX
                        )
                    )
                }
            }
        }
        return out
    }

    override fun getMessageById(messageId: String): SmsRecord? {
        val cleanId = messageId.trim()
        if (cleanId.isBlank()) return null
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE
        )
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            projection,
            "${Telephony.Sms._ID} = ?",
            arrayOf(cleanId),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idIdx = cursor.getColumnIndex(Telephony.Sms._ID)
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)
                val address = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty().ifBlank { "Unknown" } else "Unknown"
                return SmsRecord(
                    id = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else cleanId,
                    address = address,
                    normalizedAddress = PhoneNumberNormalizer.normalize(address),
                    body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else "",
                    dateMillis = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L,
                    isIncoming = (if (typeIdx >= 0) cursor.getInt(typeIdx) else Telephony.Sms.MESSAGE_TYPE_INBOX) == Telephony.Sms.MESSAGE_TYPE_INBOX
                )
            }
        }
        return null
    }

    override fun sendSms(normalizedNumber: String, message: String) {
        val smsManager: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        }
        val parts = smsManager.divideMessage(message)
        if (parts.size > 1) {
            smsManager.sendMultipartTextMessage(normalizedNumber, null, parts, null, null)
        } else {
            smsManager.sendTextMessage(normalizedNumber, null, message, null, null)
        }
    }

    override fun openSmsDraft(normalizedNumber: String, message: String) {
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:$normalizedNumber")
            putExtra("sms_body", message)
            putExtra(Intent.EXTRA_TEXT, message)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    override fun openSmsThread(normalizedNumber: String) {
        val uri = if (normalizedNumber.isNotBlank()) {
            Uri.parse("smsto:$normalizedNumber")
        } else {
            Uri.parse("smsto:")
        }
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    override fun deleteSms(messageId: String): Boolean {
        val defaultPkg = Telephony.Sms.getDefaultSmsPackage(context)
        if (defaultPkg.isNullOrBlank() || defaultPkg != context.packageName) {
            return false
        }
        val rows = context.contentResolver.delete(
            Telephony.Sms.CONTENT_URI,
            "${Telephony.Sms._ID} = ?",
            arrayOf(messageId.trim())
        )
        return rows > 0
    }
}
