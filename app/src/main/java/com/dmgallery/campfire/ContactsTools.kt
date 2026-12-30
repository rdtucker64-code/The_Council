package com.dmgallery.campfire

import android.Manifest
import android.content.Context
import android.util.Log
import com.dmgallery.campfire.assistant.AndroidContactsProvider
import com.dmgallery.campfire.assistant.AndroidPhonePermissionChecker
import com.dmgallery.campfire.assistant.ContactCreateRequest
import com.dmgallery.campfire.assistant.ContactRecord
import com.dmgallery.campfire.assistant.ContactUpdateRequest
import com.dmgallery.campfire.assistant.ContactsProvider
import com.dmgallery.campfire.assistant.OutwardActionKind
import com.dmgallery.campfire.assistant.PhoneActionGate
import com.dmgallery.campfire.assistant.PhoneNumberNormalizer
import com.dmgallery.campfire.assistant.PhonePermissionChecker
import com.dmgallery.campfire.assistant.PhonePrivacyPolicy
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet

/**
 * Assistant toolset for structured phone Contacts reads and approval-gated writes.
 *
 * - Reads (listContacts, readContact, searchContacts) are Android-permission-gated (READ_CONTACTS),
 *   require no approval card, cap list output, and notify [onPhoneReadUsed] so contact details are
 *   never written to session notes or long-term memory.
 * - Writes (addContact, editContact, deleteContact) accept structured fields only (never raw
 *   ContentValues), validate & normalize in Kotlin, detect duplicates, and ALWAYS stage through
 *   [PhoneActionGate] with zero silent mutations.
 */
class ContactsTools(
    private val context: Context,
    private val turnGuard: TurnGuard? = null,
    private val onSources: (String) -> Unit = {},
    private val actionGate: PhoneActionGate? = null,
    private val contactsProvider: ContactsProvider = AndroidContactsProvider(context),
    private val permissionChecker: PhonePermissionChecker = AndroidPhonePermissionChecker(context),
    private val onPhoneReadUsed: () -> Unit = {},
    private val onPermissionRequired: (List<String>) -> Unit = {}
) : ToolSet {

    private val tag = "ContactsTools"

    private fun logError(msg: String, t: Throwable) {
        try {
            Log.e(tag, msg, t)
        } catch (_: Throwable) {
            // Unstubbed Log in pure JVM unit tests
        }
    }

    private fun requirePermissions(required: List<String>): String? {
        val missing = required.filter { perm ->
            when (perm) {
                Manifest.permission.READ_CONTACTS -> !permissionChecker.hasReadContacts()
                Manifest.permission.WRITE_CONTACTS -> !permissionChecker.hasWriteContacts()
                else -> true
            }
        }
        if (missing.isEmpty()) return null
        onPermissionRequired(missing)
        val joined = missing.joinToString(", ")
        return "PERMISSION_REQUIRED: $joined. Grant Contacts permission in Settings > Permissions & Defaults (or tap Grant) to use this action."
    }

    @Tool(description = "List contacts from the phone address book (capped at 25). Read-only, no approval needed.")
    fun listContacts(
        @ToolParam(description = "Maximum contacts to return, between 1 and 25") limit: Int
    ): String {
        requirePermissions(listOf(Manifest.permission.READ_CONTACTS))?.let { return it }
        return try {
            onPhoneReadUsed()
            val capped = limit.coerceIn(1, PhonePrivacyPolicy.MAX_LIST_CONTACTS)
            val contacts = contactsProvider.listContacts(capped).take(capped)
            if (contacts.isEmpty()) {
                onSources("Contacts: 0 listed")
                return "No contacts found on this device."
            }
            onSources("Contacts: ${contacts.size} listed")
            buildString {
                append("Contacts (showing ${contacts.size}, capped at ${PhonePrivacyPolicy.MAX_LIST_CONTACTS}):\n")
                for (c in contacts) {
                    val primary = c.primaryPhone?.let { "${it.normalizedNumber} (${it.label})" } ?: "no phone"
                    append("- [ID: ${c.id}] ${c.displayName} — $primary\n")
                }
            }.trimEnd()
        } catch (t: Throwable) {
            logError("listContacts error", t)
            "Could not list contacts: ${t.message}"
        }
    }

    @Tool(description = "Read full details for one contact by ID or name (phones, labels, emails, notes). Read-only, no approval needed.")
    fun readContact(
        @ToolParam(description = "Contact ID (e.g. '42') or contact name (e.g. 'Mom')") queryOrId: String
    ): String {
        requirePermissions(listOf(Manifest.permission.READ_CONTACTS))?.let { return it }
        val clean = queryOrId.trim()
        if (clean.isBlank()) return "Contact name or ID cannot be empty."
        return try {
            onPhoneReadUsed()
            val resolved = resolveSingleOrCandidates(clean)
            if (resolved.isEmpty()) {
                onSources("Contacts: 0 matched")
                return "No contact found matching '$clean'."
            }
            if (resolved.size > 1) {
                onSources("Contacts: ${resolved.size} matched")
                return formatDisambiguation(clean, resolved)
            }
            val c = resolved.first()
            onSources("Contacts: 1 read")
            formatFullContact(c)
        } catch (t: Throwable) {
            logError("readContact error", t)
            "Could not read contact: ${t.message}"
        }
    }

    @Tool(description = "Search the phone contact book by name or phone number (capped at 10 results). Read-only, no approval needed.")
    fun searchContacts(
        @ToolParam(description = "Name, partial name, or digits to search for, e.g. 'John'") query: String
    ): String {
        requirePermissions(listOf(Manifest.permission.READ_CONTACTS))?.let { return it }
        val clean = query.trim()
        if (clean.isBlank()) return "Search query cannot be empty."
        return try {
            onPhoneReadUsed()
            val results = contactsProvider.searchContacts(clean, 10).take(10)
            if (results.isEmpty()) {
                onSources("Contacts: 0 matched")
                return "No contacts found matching '$clean'."
            }
            onSources("Contacts: ${results.size} matched")
            results.joinToString("\n") { c ->
                val phones = if (c.phones.isEmpty()) {
                    "no phone"
                } else {
                    c.phones.joinToString(", ") { "${it.normalizedNumber} (${it.label})" }
                }
                "[ID: ${c.id}] ${c.displayName}: $phones"
            }
        } catch (t: Throwable) {
            logError("searchContacts error", t)
            "Could not search contacts: ${t.message}"
        }
    }

    @Tool(description = "Propose adding a new contact with structured fields (name, phone number, label, notes). Always stages an approval card; never writes without user approval.")
    fun addContact(
        @ToolParam(description = "Full display name (required)") name: String,
        @ToolParam(description = "Phone number, e.g. '555-123-4567' or '+15551234567' (required)") number: String,
        @ToolParam(description = "Phone label such as 'Mobile', 'Home', 'Work', or empty for Mobile") label: String,
        @ToolParam(description = "Optional contact notes, or empty string if none") notes: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            actionGate?.recordBlocked(
                OutwardActionKind.ADD_CONTACT,
                name.trim(),
                "Blocked by TurnGuard (web search used in this turn)"
            )
            return "Refused: Web search was used in this turn. Adding contacts based on web content requires explicit user confirmation."
        }
        requirePermissions(listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS))?.let { return it }

        val gate = actionGate
            ?: return "Approval gate unavailable: cannot add a contact without explicit user approval."

        val cleanName = name.trim()
        if (cleanName.isBlank()) return "Contact name is required."

        val normalizedNumber = PhoneNumberNormalizer.normalize(number)
            ?: return "Invalid phone number '$number'. Provide a valid 7 to 15 digit phone number."

        val normalizedLabel = PhoneNumberNormalizer.normalizeLabel(label)
        val cleanNotes = notes.trim()

        return try {
            // Hard reject duplicate normalized phone number
            val numberDuplicates = contactsProvider.findByNormalizedNumber(normalizedNumber)
            if (numberDuplicates.isNotEmpty()) {
                val existing = numberDuplicates.first()
                return "Duplicate phone number: $normalizedNumber already belongs to ${existing.displayName} (ID: ${existing.id}). Use editContact to update that contact instead."
            }

            // Duplicate exact name = warning on approval card, NOT hard reject
            val nameMatches = contactsProvider.findByExactName(cleanName)
            val warning = if (nameMatches.isNotEmpty()) {
                val existingSummary = nameMatches.joinToString("; ") { c ->
                    val p = c.primaryPhone?.normalizedNumber ?: "no number"
                    "${c.displayName} ($p, ID: ${c.id})"
                }
                "Warning: A contact named \"$cleanName\" already exists ($existingSummary). Approve to add a separate contact anyway."
            } else {
                null
            }

            val request = ContactCreateRequest(
                name = cleanName,
                number = normalizedNumber,
                normalizedNumber = normalizedNumber,
                label = normalizedLabel,
                notes = cleanNotes
            )

            val contentSummary = buildString {
                append("Name: $cleanName\n")
                append("Phone ($normalizedLabel): $normalizedNumber")
                if (cleanNotes.isNotBlank()) {
                    append("\nNotes: $cleanNotes")
                }
            }

            gate.requestApproval(
                kind = OutwardActionKind.ADD_CONTACT,
                title = "Add Contact",
                recipient = "$cleanName ($normalizedNumber)",
                content = contentSummary,
                irreversible = false,
                irreversibilityLabel = "Adds a new contact to your phone address book",
                warning = warning,
                execute = {
                    val created = contactsProvider.insertContact(request)
                    onSources("Contact added: ${created.displayName}")
                    "Contact added: ${created.displayName} ($normalizedNumber, $normalizedLabel)."
                }
            )
        } catch (t: Throwable) {
            logError("addContact error", t)
            "Could not prepare contact creation: ${t.message}"
        }
    }

    @Tool(description = "Propose editing an existing contact. Empty string for any new* field keeps the existing value. Always stages an approval card showing old -> new changes.")
    fun editContact(
        @ToolParam(description = "Existing contact ID or exact/unique name to edit") contactQueryOrId: String,
        @ToolParam(description = "New display name, or empty string '' to keep existing name") newName: String,
        @ToolParam(description = "New phone number, or empty string '' to keep existing number") newNumber: String,
        @ToolParam(description = "New phone label (Mobile/Home/Work/Other), or empty string '' to keep existing label") newLabel: String,
        @ToolParam(description = "New notes text, or empty string '' to keep existing notes") newNotes: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            actionGate?.recordBlocked(
                OutwardActionKind.EDIT_CONTACT,
                contactQueryOrId.trim(),
                "Blocked by TurnGuard (web search used in this turn)"
            )
            return "Refused: Web search was used in this turn. Editing contacts based on web content requires explicit user confirmation."
        }
        requirePermissions(listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS))?.let { return it }

        val gate = actionGate
            ?: return "Approval gate unavailable: cannot edit a contact without explicit user approval."

        val targetQuery = contactQueryOrId.trim()
        if (targetQuery.isBlank()) return "Specify the contact ID or name to edit."

        return try {
            val resolved = resolveSingleOrCandidates(targetQuery)
            if (resolved.isEmpty()) {
                return "No contact found matching '$targetQuery'."
            }
            if (resolved.size > 1) {
                return formatDisambiguation(targetQuery, resolved)
            }
            val existing = resolved.first()

            // Empty string = keep existing value
            val finalName = newName.trim().ifBlank { existing.displayName }
            val existingPhone = existing.primaryPhone
            val finalNumber = if (newNumber.isBlank()) {
                existingPhone?.normalizedNumber
                    ?: return "Contact '${existing.displayName}' has no existing phone number; provide a valid phone number."
            } else {
                PhoneNumberNormalizer.normalize(newNumber)
                    ?: return "Invalid phone number '$newNumber'. Provide a valid 7 to 15 digit phone number."
            }
            val finalLabel = if (newLabel.isBlank()) {
                existingPhone?.label?.ifBlank { "Mobile" } ?: "Mobile"
            } else {
                PhoneNumberNormalizer.normalizeLabel(newLabel)
            }
            val finalNotes = if (newNotes.isBlank()) existing.notes else newNotes.trim()

            // Hard reject duplicate normalized phone number owned by another contact
            if (finalNumber != existingPhone?.normalizedNumber) {
                val collisions = contactsProvider.findByNormalizedNumber(finalNumber)
                    .filterNot { it.id == existing.id }
                if (collisions.isNotEmpty()) {
                    val other = collisions.first()
                    return "Duplicate phone number: $finalNumber already belongs to ${other.displayName} (ID: ${other.id})."
                }
            }

            // Duplicate exact name with another contact = warning on approval card, not hard reject
            val warning = if (!finalName.equals(existing.displayName, ignoreCase = true)) {
                val sameName = contactsProvider.findByExactName(finalName)
                    .filterNot { it.id == existing.id }
                if (sameName.isNotEmpty()) {
                    val other = sameName.first()
                    val p = other.primaryPhone?.normalizedNumber ?: "no number"
                    "Warning: Another contact named \"$finalName\" already exists ($p, ID: ${other.id})."
                } else null
            } else null

            val diffLines = mutableListOf<String>()
            if (finalName != existing.displayName) {
                diffLines.add("Name: ${existing.displayName} -> $finalName")
            }
            if (finalNumber != existingPhone?.normalizedNumber) {
                diffLines.add("Phone: ${existingPhone?.normalizedNumber ?: "(none)"} -> $finalNumber")
            }
            if (!finalLabel.equals(existingPhone?.label ?: "Mobile", ignoreCase = true)) {
                diffLines.add("Label: ${existingPhone?.label ?: "(none)"} -> $finalLabel")
            }
            if (finalNotes != existing.notes) {
                diffLines.add("Notes: ${existing.notes.ifBlank { "(none)" }} -> $finalNotes")
            }

            if (diffLines.isEmpty()) {
                return "No changes detected for ${existing.displayName} (empty fields keep existing values)."
            }

            val request = ContactUpdateRequest(
                contactId = existing.id,
                newName = finalName,
                newNumber = finalNumber,
                newNormalizedNumber = finalNumber,
                newLabel = finalLabel,
                newNotes = finalNotes
            )

            gate.requestApproval(
                kind = OutwardActionKind.EDIT_CONTACT,
                title = "Edit Contact",
                recipient = "${existing.displayName} (ID: ${existing.id})",
                content = diffLines.joinToString("\n"),
                irreversible = false,
                irreversibilityLabel = "Updates existing contact in your phone address book",
                diffLines = diffLines,
                warning = warning,
                execute = {
                    val updated = contactsProvider.updateContact(existing, request)
                    onSources("Contact updated: ${updated.displayName}")
                    "Contact updated: ${updated.displayName} (${diffLines.joinToString("; ")})."
                }
            )
        } catch (t: Throwable) {
            logError("editContact error", t)
            "Could not prepare contact edit: ${t.message}"
        }
    }

    @Tool(description = "Propose permanently deleting an existing contact by ID or name. Always stages an irreversible approval card; never deletes without user approval.")
    fun deleteContact(
        @ToolParam(description = "Existing contact ID or exact/unique name to delete") contactQueryOrId: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            actionGate?.recordBlocked(
                OutwardActionKind.DELETE_CONTACT,
                contactQueryOrId.trim(),
                "Blocked by TurnGuard (web search used in this turn)"
            )
            return "Refused: Web search was used in this turn. Deleting contacts based on web content requires explicit user confirmation."
        }
        requirePermissions(listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS))?.let { return it }

        val gate = actionGate
            ?: return "Approval gate unavailable: cannot delete a contact without explicit user approval."

        val targetQuery = contactQueryOrId.trim()
        if (targetQuery.isBlank()) return "Specify the contact ID or name to delete."

        return try {
            val resolved = resolveSingleOrCandidates(targetQuery)
            if (resolved.isEmpty()) {
                return "No contact found matching '$targetQuery'."
            }
            if (resolved.size > 1) {
                return formatDisambiguation(targetQuery, resolved)
            }
            val target = resolved.first()
            val primaryNum = target.primaryPhone?.let { "${it.normalizedNumber} (${it.label})" } ?: "no phone"

            gate.requestApproval(
                kind = OutwardActionKind.DELETE_CONTACT,
                title = "Delete Contact",
                recipient = "${target.displayName} ($primaryNum)",
                content = "Contact ID: ${target.id}\nName: ${target.displayName}\nPhone: $primaryNum",
                irreversible = true,
                irreversibilityLabel = "Irreversible — permanently deletes this contact",
                execute = {
                    val deleted = contactsProvider.deleteContact(target.id)
                    if (deleted) {
                        onSources("Contact deleted: ${target.displayName}")
                        "Deleted contact ${target.displayName} ($primaryNum)."
                    } else {
                        "Contact ${target.displayName} could not be deleted (may have already been removed)."
                    }
                }
            )
        } catch (t: Throwable) {
            logError("deleteContact error", t)
            "Could not prepare contact deletion: ${t.message}"
        }
    }

    private fun resolveSingleOrCandidates(queryOrId: String): List<ContactRecord> {
        contactsProvider.getContactById(queryOrId)?.let { return listOf(it) }
        val exact = contactsProvider.findByExactName(queryOrId)
        if (exact.isNotEmpty()) return exact
        if (PhoneNumberNormalizer.isLikelyPhoneNumber(queryOrId)) {
            val byNum = contactsProvider.findByNormalizedNumber(queryOrId)
            if (byNum.isNotEmpty()) return byNum
        }
        return contactsProvider.searchContacts(queryOrId, 10)
    }

    private fun formatDisambiguation(query: String, candidates: List<ContactRecord>): String = buildString {
        append("Multiple contacts match '$query'. Ask the user which one by ID or full name:\n")
        candidates.take(10).forEach { c ->
            val p = c.primaryPhone?.let { "${it.normalizedNumber} (${it.label})" } ?: "no phone"
            append("- [ID: ${c.id}] ${c.displayName} — $p\n")
        }
    }.trimEnd()

    private fun formatFullContact(c: ContactRecord): String = buildString {
        append("Contact [ID: ${c.id}]\n")
        append("Name: ${c.displayName}\n")
        if (c.phones.isEmpty()) {
            append("Phones: (none)\n")
        } else {
            append("Phones:\n")
            c.phones.forEach { p ->
                append("- ${p.normalizedNumber} (${p.label})\n")
            }
        }
        if (c.emails.isNotEmpty()) {
            append("Emails: ${c.emails.joinToString(", ")}\n")
        }
        if (c.notes.isNotBlank()) {
            append("Notes: ${c.notes}\n")
        }
    }.trimEnd()
}
