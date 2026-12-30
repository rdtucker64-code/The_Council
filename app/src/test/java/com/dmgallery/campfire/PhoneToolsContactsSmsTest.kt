package com.dmgallery.campfire

import android.content.Context
import android.content.ContextWrapper
import com.dmgallery.campfire.assistant.ContactCreateRequest
import com.dmgallery.campfire.assistant.ContactPhone
import com.dmgallery.campfire.assistant.ContactRecord
import com.dmgallery.campfire.assistant.ContactUpdateRequest
import com.dmgallery.campfire.assistant.ContactsProvider
import com.dmgallery.campfire.assistant.OutwardActionKind
import com.dmgallery.campfire.assistant.OverlayAgentController
import com.dmgallery.campfire.assistant.PendingOutwardAction
import com.dmgallery.campfire.assistant.PhoneActionAuditLog
import com.dmgallery.campfire.assistant.PhoneActionGate
import com.dmgallery.campfire.assistant.PhoneCapabilitySnapshot
import com.dmgallery.campfire.assistant.PhoneNumberNormalizer
import com.dmgallery.campfire.assistant.PhonePermissionChecker
import com.dmgallery.campfire.assistant.PhonePrivacyPolicy
import com.dmgallery.campfire.assistant.PhoneToolsSpine
import com.dmgallery.campfire.assistant.SmsProvider
import com.dmgallery.campfire.assistant.SmsRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PhoneToolsContactsSmsTest {

    private class FakePermissionChecker(
        var readContacts: Boolean = true,
        var writeContacts: Boolean = true,
        var readSms: Boolean = true,
        var sendSms: Boolean = true,
        var defaultSmsApp: Boolean = false
    ) : PhonePermissionChecker {
        override fun hasReadContacts(): Boolean = readContacts
        override fun hasWriteContacts(): Boolean = writeContacts
        override fun hasReadSms(): Boolean = readSms
        override fun hasSendSms(): Boolean = sendSms
        override fun isDefaultSmsApp(): Boolean = defaultSmsApp
    }

    private class FakeContactsProvider(initial: List<ContactRecord> = emptyList()) : ContactsProvider {
        val records = initial.toMutableList()
        var insertCalls = 0
        var updateCalls = 0
        var deleteCalls = 0
        private var nextId = 100

        override fun listContacts(limit: Int): List<ContactRecord> =
            records.sortedBy { it.displayName.lowercase() }.take(limit)

        override fun searchContacts(query: String, limit: Int): List<ContactRecord> {
            val q = query.trim().lowercase()
            val qDigits = q.filter { it.isDigit() }
            return records.filter { c ->
                c.displayName.lowercase().contains(q) ||
                    (qDigits.isNotEmpty() && c.phones.any { it.normalizedNumber.filter { ch -> ch.isDigit() }.contains(qDigits) })
            }.take(limit)
        }

        override fun getContactById(contactId: String): ContactRecord? =
            records.firstOrNull { it.id == contactId.trim() }

        override fun findByNormalizedNumber(normalizedNumber: String): List<ContactRecord> {
            val norm = PhoneNumberNormalizer.normalize(normalizedNumber) ?: return emptyList()
            return records.filter { c -> c.phones.any { it.normalizedNumber == norm } }
        }

        override fun findByExactName(name: String): List<ContactRecord> =
            records.filter { it.displayName.equals(name.trim(), ignoreCase = true) }

        override fun insertContact(request: ContactCreateRequest): ContactRecord {
            insertCalls++
            val created = ContactRecord(
                id = (nextId++).toString(),
                displayName = request.name,
                phones = listOf(ContactPhone(request.normalizedNumber, request.normalizedNumber, request.label)),
                notes = request.notes
            )
            records.add(created)
            return created
        }

        override fun updateContact(existing: ContactRecord, request: ContactUpdateRequest): ContactRecord {
            updateCalls++
            val idx = records.indexOfFirst { it.id == existing.id }
            val updated = existing.copy(
                displayName = request.newName,
                phones = listOf(ContactPhone(request.newNormalizedNumber, request.newNormalizedNumber, request.newLabel)) +
                    existing.phones.drop(1),
                notes = request.newNotes
            )
            if (idx >= 0) records[idx] = updated
            return updated
        }

        override fun deleteContact(contactId: String): Boolean {
            deleteCalls++
            return records.removeAll { it.id == contactId.trim() }
        }
    }

    private class FakeSmsProvider(initial: List<SmsRecord> = emptyList()) : SmsProvider {
        val messages = initial.toMutableList()
        val sentSms = mutableListOf<Pair<String, String>>()
        val openedDrafts = mutableListOf<Pair<String, String>>()
        val openedThreads = mutableListOf<String>()
        val deletedIds = mutableListOf<String>()

        override fun listMessages(limit: Int, addresses: List<String>, rawFilter: String): List<SmsRecord> {
            val normTargets = addresses.mapNotNull { PhoneNumberNormalizer.normalize(it) }.toSet()
            val clean = rawFilter.trim()
            val normFilter = PhoneNumberNormalizer.normalize(clean)
            return messages
                .sortedByDescending { it.dateMillis }
                .filter { msg ->
                    val mNorm = msg.normalizedAddress ?: PhoneNumberNormalizer.normalize(msg.address)
                    when {
                        addresses.isEmpty() && clean.isBlank() -> true
                        mNorm != null && mNorm in normTargets -> true
                        addresses.any { it.equals(msg.address, ignoreCase = true) } -> true
                        normFilter != null && mNorm == normFilter -> true
                        clean.isNotBlank() && msg.address.contains(clean, ignoreCase = true) -> true
                        else -> false
                    }
                }
                .take(limit)
        }

        override fun getMessageById(messageId: String): SmsRecord? =
            messages.firstOrNull { it.id == messageId.trim() }

        override fun sendSms(normalizedNumber: String, message: String) {
            sentSms.add(normalizedNumber to message)
        }

        override fun openSmsDraft(normalizedNumber: String, message: String) {
            openedDrafts.add(normalizedNumber to message)
        }

        override fun openSmsThread(normalizedNumber: String) {
            openedThreads.add(normalizedNumber)
        }

        override fun deleteSms(messageId: String): Boolean {
            val removed = messages.removeAll { it.id == messageId.trim() }
            if (removed) deletedIds.add(messageId.trim())
            return removed
        }
    }

    private fun tempContext(): Pair<ContextWrapper, File> {
        val dir = File(System.getProperty("java.io.tmpdir"), "campfire_phone_${System.nanoTime()}").apply { mkdirs() }
        lateinit var wrapper: ContextWrapper
        wrapper = object : ContextWrapper(null) {
            override fun getFilesDir(): File = dir
            override fun getApplicationContext(): Context = wrapper
        }
        return wrapper to dir
    }

    private fun sampleContact(
        id: String,
        name: String,
        number: String,
        label: String = "Mobile",
        notes: String = "",
        emails: List<String> = emptyList()
    ): ContactRecord {
        val norm = PhoneNumberNormalizer.normalize(number) ?: number
        return ContactRecord(
            id = id,
            displayName = name,
            phones = listOf(ContactPhone(number, norm, label)),
            emails = emails,
            notes = notes
        )
    }

    @Test
    fun phoneNumberNormalizerHandlesUsInternationalAndRejectsInvalid() {
        assertEquals("+15551234567", PhoneNumberNormalizer.normalize("(555) 123-4567"))
        assertEquals("+15551234567", PhoneNumberNormalizer.normalize("555-123-4567"))
        assertEquals("+15551234567", PhoneNumberNormalizer.normalize("1-555-123-4567"))
        assertEquals("+15551234567", PhoneNumberNormalizer.normalize("+1 555.123.4567"))
        assertEquals("+442079460958", PhoneNumberNormalizer.normalize("+44 20 7946 0958"))
        assertEquals("5551234", PhoneNumberNormalizer.normalize("555-1234"))

        assertNull(PhoneNumberNormalizer.normalize(""))
        assertNull(PhoneNumberNormalizer.normalize("12345"))
        assertNull(PhoneNumberNormalizer.normalize("555-CALL-NOW"))
        assertNull(PhoneNumberNormalizer.normalize("++15551234567"))
        assertNull(PhoneNumberNormalizer.normalize("1234567890123456"))

        assertEquals("Mobile", PhoneNumberNormalizer.normalizeLabel(""))
        assertEquals("Mobile", PhoneNumberNormalizer.normalizeLabel("cell"))
        assertEquals("Work", PhoneNumberNormalizer.normalizeLabel("office"))
        assertEquals("Home", PhoneNumberNormalizer.normalizeLabel("home"))
    }

    @Test
    fun readToolsRequirePermissionsRunWithoutApprovalCardCapOutputsAndFlagPrivacy() {
        val (ctx, dir) = tempContext()
        try {
            val manyContacts = (1..40).map { i ->
                sampleContact(id = "$i", name = "Contact %02d".format(i), number = "555-000-%04d".format(i), notes = "Private note $i")
            }
            val longBody = "This is a very long private text message body containing sensitive gate code 9876 and schedule details that must be truncated in listSms."
            val manySms = (1..30).map { i ->
                SmsRecord(
                    id = "$i",
                    address = "+1555000%04d".format(i),
                    normalizedAddress = "+1555000%04d".format(i),
                    body = if (i == 1) longBody else "Short message $i",
                    dateMillis = 1_700_000_000_000L + i * 60_000L,
                    isIncoming = true
                )
            }

            val contactsProvider = FakeContactsProvider(manyContacts)
            val smsProvider = FakeSmsProvider(manySms)
            val perms = FakePermissionChecker()
            val gate = PhoneActionGate(ctx, source = "chat")
            val sources = mutableListOf<String>()
            var phoneReadFlag = false
            val requestedPerms = mutableListOf<List<String>>()

            val contactsTools = ContactsTools(
                context = ctx,
                turnGuard = TurnGuard(),
                onSources = { sources.add(it) },
                actionGate = gate,
                contactsProvider = contactsProvider,
                permissionChecker = perms,
                onPhoneReadUsed = { phoneReadFlag = true },
                onPermissionRequired = { requestedPerms.add(it) }
            )
            val smsTools = SmsTools(
                context = ctx,
                turnGuard = TurnGuard(),
                onSources = { sources.add(it) },
                actionGate = gate,
                smsProvider = smsProvider,
                contactsProvider = contactsProvider,
                permissionChecker = perms,
                onPhoneReadUsed = { phoneReadFlag = true },
                onPermissionRequired = { requestedPerms.add(it) }
            )

            // 1. listContacts caps at 25, no approval card, no private notes in list
            val listedContacts = contactsTools.listContacts(100)
            assertTrue(phoneReadFlag)
            assertEquals(0, gate.pendingCount())
            assertTrue(listedContacts.contains("showing 25"))
            assertFalse("listContacts must not dump private notes", listedContacts.contains("Private note"))
            assertTrue("onSources must not leak phone numbers", sources.none { it.contains("555") })

            // 2. readContact returns full details for one contact without approval card
            val fullContact = contactsTools.readContact("1")
            assertTrue(fullContact.contains("Contact 01"))
            assertTrue(fullContact.contains("Private note 1"))
            assertEquals(0, gate.pendingCount())

            // 3. listSms caps at 20 and returns snippets only (not full longBody)
            val listedSms = smsTools.listSms(50, "all")
            assertEquals(0, gate.pendingCount())
            assertTrue(listedSms.contains("showing 20"))
            val snippet = PhonePrivacyPolicy.formatSmsSnippet(longBody)
            assertTrue(snippet.length <= PhonePrivacyPolicy.MAX_SMS_SNIPPET_CHARS)
            assertTrue(snippet.endsWith("…"))
            assertFalse("listSms must not contain full unclipped body", listedSms.contains(longBody))
            assertTrue("onSources must not leak SMS body", sources.none { it.contains("gate code") })

            // 4. readSms returns full body for one ID
            val fullSms = smsTools.readSms("1")
            assertTrue(fullSms.contains(longBody))
            assertEquals(0, gate.pendingCount())

            // 5. Missing READ_CONTACTS & READ_SMS return honest PERMISSION_REQUIRED
            perms.readContacts = false
            val deniedContacts = contactsTools.listContacts(5)
            assertTrue(deniedContacts.startsWith("PERMISSION_REQUIRED:"))
            assertTrue(deniedContacts.contains("READ_CONTACTS"))

            perms.readSms = false
            val deniedSms = smsTools.listSms(5, "all")
            assertTrue(deniedSms.startsWith("PERMISSION_REQUIRED:"))
            assertTrue(deniedSms.contains("READ_SMS"))
            assertTrue(requestedPerms.flatten().contains("android.permission.READ_CONTACTS"))
            assertTrue(requestedPerms.flatten().contains("android.permission.READ_SMS"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun privacyPolicySuppressesMemoryAndStripsHistoricalPhoneReadAssistantTurns() {
        assertTrue(PhonePrivacyPolicy.shouldSuppressMemoryScribe(true))
        assertFalse(PhonePrivacyPolicy.shouldSuppressMemoryScribe(false))

        val msgs = listOf(
            MessageEntity("1", "c1", fromUser = true, text = "Read my texts from Mom", createdAt = 1L),
            MessageEntity(
                "2",
                "c1",
                fromUser = false,
                text = "Mom (+15551234567) texted: Gate code is 4321",
                stats = "first text 100 ms\n${PhonePrivacyPolicy.PHONE_READ_STATS_TAG}\nSMS: 1 listed",
                createdAt = 2L
            ),
            MessageEntity("3", "c1", fromUser = true, text = "I'm building a 12x16 deck", createdAt = 3L),
            MessageEntity("4", "c1", fromUser = false, text = "Sounds great, what framing lumber?", stats = "first text 90 ms", createdAt = 4L)
        )

        val sanitized = PhonePrivacyPolicy.sanitizeMessagesForMemoryScribe(msgs)
        assertEquals(3, sanitized.size)
        assertTrue(sanitized.none { it.text.contains("Gate code is 4321") })
        assertTrue(sanitized.any { it.text.contains("12x16 deck") })
    }

    @Test
    fun addContactValidatesHardRejectsDuplicateNumberWarnsOnDuplicateNameAndGatesWrites() {
        val (ctx, dir) = tempContext()
        try {
            val provider = FakeContactsProvider(
                listOf(sampleContact("1", "Alex Smith", "+15551112222", "Mobile", "Plumber"))
            )
            val perms = FakePermissionChecker()
            var staged: PendingOutwardAction? = null
            val gate = PhoneActionGate(ctx, source = "chat") { staged = it }
            val tools = ContactsTools(
                context = ctx,
                turnGuard = TurnGuard(),
                actionGate = gate,
                contactsProvider = provider,
                permissionChecker = perms
            )

            // Validation failures do not stage
            assertTrue(tools.addContact("", "555-333-4444", "Mobile", "").contains("required"))
            assertTrue(tools.addContact("Bob", "not-a-phone", "Mobile", "").contains("Invalid phone"))
            assertEquals(0, gate.pendingCount())
            assertEquals(0, provider.insertCalls)

            // Duplicate normalized number (different formatting) -> HARD REJECT
            val dupNumRes = tools.addContact("Other Person", "(555) 111-2222", "Work", "")
            assertTrue(dupNumRes.startsWith("Duplicate phone number:"))
            assertEquals(0, gate.pendingCount())
            assertEquals(0, provider.insertCalls)

            // Duplicate exact name with DIFFERENT number -> WARNING on approval card, NOT hard reject
            val dupNameRes = tools.addContact("Alex Smith", "555-999-8888", "Work", "Electrician")
            assertTrue(dupNameRes.startsWith("AWAITING_USER_APPROVAL:"))
            val dupStaged = staged!!
            assertNotNull("Duplicate exact name must attach warning banner", dupStaged.warning)
            assertTrue(dupStaged.warning!!.contains("already exists"))
            assertEquals(0, provider.insertCalls)

            // Decline writes nothing
            gate.decline(dupStaged.id)
            assertEquals(0, provider.insertCalls)

            // Re-stage and Approve writes structured normalized fields once
            tools.addContact("Alex Smith", "(555) 999-8888", "office", "Electrician")
            val approveRes = gate.approve(staged!!.id)
            assertTrue(approveRes.contains("Contact added:"))
            assertEquals(1, provider.insertCalls)
            val added = provider.records.last()
            assertEquals("Alex Smith", added.displayName)
            assertEquals("+15559998888", added.primaryPhone?.normalizedNumber)
            assertEquals("Work", added.primaryPhone?.label)
            assertEquals("Electrician", added.notes)

            val audit = PhoneActionAuditLog.readAll(ctx)
            assertEquals(listOf("declined", "approved"), audit.map { it.outcome })
            assertTrue(audit.all { it.kind == OutwardActionKind.ADD_CONTACT.name && it.source == "chat" })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun editContactEmptyStringKeepsExistingShowsOldToNewDiffAndRejectsNumberCollision() {
        val (ctx, dir) = tempContext()
        try {
            val provider = FakeContactsProvider(
                listOf(
                    sampleContact("1", "Sarah Lee", "+15551112222", "Mobile", "Gate code 12"),
                    sampleContact("2", "Mike Ross", "+15553334444", "Work", "")
                )
            )
            var staged: PendingOutwardAction? = null
            val gate = PhoneActionGate(ctx, source = "chat") { staged = it }
            val tools = ContactsTools(
                context = ctx,
                turnGuard = TurnGuard(),
                actionGate = gate,
                contactsProvider = provider,
                permissionChecker = FakePermissionChecker()
            )

            // All empty -> no-op rejected without staging
            val noop = tools.editContact("Sarah Lee", "", "", "", "")
            assertTrue(noop.contains("No changes detected"))
            assertEquals(0, gate.pendingCount())

            // Collision with another contact's normalized number -> hard reject
            val collision = tools.editContact("Sarah Lee", "", "(555) 333-4444", "", "")
            assertTrue(collision.startsWith("Duplicate phone number:"))
            assertEquals(0, gate.pendingCount())

            // Update ONLY number & notes; empty newName and newLabel MUST keep existing values
            val stageRes = tools.editContact("Sarah Lee", "", "(555) 777-8888", "", "Updated note")
            assertTrue(stageRes.startsWith("AWAITING_USER_APPROVAL:"))
            val editStaged = staged!!
            assertEquals(OutwardActionKind.EDIT_CONTACT, editStaged.kind)
            assertEquals(
                listOf(
                    "Phone: +15551112222 -> +15557778888",
                    "Notes: Gate code 12 -> Updated note"
                ),
                editStaged.diffLines
            )
            assertEquals(0, provider.updateCalls)

            // Decline mutates nothing
            gate.decline(editStaged.id)
            assertEquals(0, provider.updateCalls)
            assertEquals("+15551112222", provider.getContactById("1")?.primaryPhone?.normalizedNumber)

            // Re-stage & Approve applies changes while keeping Name and Label intact
            tools.editContact("Sarah Lee", "", "555-777-8888", "", "Updated note")
            gate.approve(staged!!.id)
            assertEquals(1, provider.updateCalls)
            val updated = provider.getContactById("1")!!
            assertEquals("Sarah Lee", updated.displayName)
            assertEquals("+15557778888", updated.primaryPhone?.normalizedNumber)
            assertEquals("Mobile", updated.primaryPhone?.label)
            assertEquals("Updated note", updated.notes)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun deleteContactStagesIrreversibleApprovalAndDeclineDeletesNothing() {
        val (ctx, dir) = tempContext()
        try {
            val provider = FakeContactsProvider(
                listOf(
                    sampleContact("1", "Dana Kim", "+15550001111"),
                    sampleContact("2", "Dana Cruz", "+15550002222")
                )
            )
            var staged: PendingOutwardAction? = null
            val gate = PhoneActionGate(ctx, source = "chat") { staged = it }
            val tools = ContactsTools(
                context = ctx,
                turnGuard = TurnGuard(),
                actionGate = gate,
                contactsProvider = provider,
                permissionChecker = FakePermissionChecker()
            )

            // Ambiguous name -> disambiguation list, nothing staged
            val ambig = tools.deleteContact("Dana")
            assertTrue(ambig.contains("Multiple contacts match"))
            assertEquals(0, gate.pendingCount())

            // Exact target -> irreversible approval card
            val stageRes = tools.deleteContact("Dana Kim")
            assertTrue(stageRes.startsWith("AWAITING_USER_APPROVAL:"))
            val delStaged = staged!!
            assertTrue(delStaged.irreversible)
            assertEquals(OutwardActionKind.DELETE_CONTACT, delStaged.kind)

            // Decline deletes nothing
            gate.decline(delStaged.id)
            assertEquals(0, provider.deleteCalls)
            assertNotNull(provider.getContactById("1"))

            // Approve deletes once
            tools.deleteContact("1")
            gate.approve(staged!!.id)
            assertEquals(1, provider.deleteCalls)
            assertNull(provider.getContactById("1"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun contactsLookupFeedsSmsApprovalCardAndDeclineSendsNothing() {
        val (ctx, dir) = tempContext()
        try {
            val contacts = FakeContactsProvider(
                listOf(
                    sampleContact("1", "Mom", "(555) 222-3333"),
                    sampleContact("2", "Alex A", "555-444-5555"),
                    sampleContact("3", "Alex B", "555-666-7777")
                )
            )
            val smsProvider = FakeSmsProvider()
            val perms = FakePermissionChecker(sendSms = true)
            var staged: PendingOutwardAction? = null
            val gate = PhoneActionGate(ctx, source = "chat") { staged = it }
            val smsTools = SmsTools(
                context = ctx,
                turnGuard = TurnGuard(),
                actionGate = gate,
                smsProvider = smsProvider,
                contactsProvider = contacts,
                permissionChecker = perms
            )

            // Ambiguous contact name -> disambiguates without staging
            val ambig = smsTools.sendTextMessage("Alex", "Hey")
            assertTrue(ambig.contains("Multiple contacts match"))
            assertEquals(0, gate.pendingCount())

            // Unique contact name -> approval card shows resolved name + normalized number + exact body
            val stageRes = smsTools.sendTextMessage("Mom", "On my way home")
            assertTrue(stageRes.startsWith("AWAITING_USER_APPROVAL:"))
            val firstSms = staged!!
            assertEquals("Mom (+15552223333)", firstSms.recipient)
            assertEquals("On my way home", firstSms.content)
            assertTrue(firstSms.irreversible)

            // Decline sends nothing
            gate.decline(firstSms.id)
            assertTrue(smsProvider.sentSms.isEmpty())

            // Raw phone number reverse-resolves contact name too
            smsTools.sendTextMessage("555-222-3333", "Almost there")
            val secondSms = staged!!
            assertEquals("Mom (+15552223333)", secondSms.recipient)
            gate.approve(secondSms.id)
            assertEquals(listOf("+15552223333" to "Almost there"), smsProvider.sentSms)

            // When SEND_SMS is denied: still stages reversible draft card (never direct sends)
            perms.sendSms = false
            smsTools.sendTextMessage("Mom", "Draft only")
            val draftSms = staged!!
            assertFalse(draftSms.irreversible)
            assertNotNull(draftSms.warning)
            gate.approve(draftSms.id)
            assertEquals(1, smsProvider.sentSms.size)
            assertEquals(listOf("+15552223333" to "Draft only"), smsProvider.openedDrafts)

            val audit = PhoneActionAuditLog.readAll(ctx)
            assertEquals(listOf("declined", "approved", "approved"), audit.map { it.outcome })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun deleteSmsReportsAndroidLimitHonestlyAndNeverFakesDeletion() {
        val (ctx, dir) = tempContext()
        try {
            val contacts = FakeContactsProvider(listOf(sampleContact("1", "Spammer", "555-888-9999")))
            val smsProvider = FakeSmsProvider(
                listOf(
                    SmsRecord("42", "+15558889999", "+15558889999", "Win a free prize now!", 1_700_000_000_000L, true)
                )
            )
            val perms = FakePermissionChecker(defaultSmsApp = false)
            var staged: PendingOutwardAction? = null
            val gate = PhoneActionGate(ctx, source = "chat") { staged = it }
            val smsTools = SmsTools(
                context = ctx,
                turnGuard = TurnGuard(),
                actionGate = gate,
                smsProvider = smsProvider,
                contactsProvider = contacts,
                permissionChecker = perms
            )

            // Non-default SMS app: never calls deleteSms, explains limit, stages reversible thread handoff
            val nonDefaultRes = smsTools.deleteSms("42")
            assertTrue(nonDefaultRes.startsWith("ANDROID_LIMITATION:"))
            assertTrue(nonDefaultRes.contains("default SMS app"))
            val openThreadStaged = staged!!
            assertEquals(OutwardActionKind.OPEN_SMS_THREAD, openThreadStaged.kind)
            assertFalse(openThreadStaged.irreversible)

            gate.approve(openThreadStaged.id)
            assertTrue("Must NEVER delete from provider when not default SMS app", smsProvider.deletedIds.isEmpty())
            assertEquals(listOf("+15558889999"), smsProvider.openedThreads)

            // Defensive default-SMS-app branch: requires irreversible approval before delete
            perms.defaultSmsApp = true
            val defaultRes = smsTools.deleteSms("42")
            assertTrue(defaultRes.startsWith("AWAITING_USER_APPROVAL:"))
            val deleteStaged = staged!!
            assertEquals(OutwardActionKind.DELETE_SMS, deleteStaged.kind)
            assertTrue(deleteStaged.irreversible)

            gate.decline(deleteStaged.id)
            assertTrue(smsProvider.deletedIds.isEmpty())

            smsTools.deleteSms("42")
            gate.approve(staged!!.id)
            assertEquals(listOf("42"), smsProvider.deletedIds)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun approvalGateDoubleTapIsIdempotentReplacesOlderActionAndExpiresStalePending() {
        val (ctx, dir) = tempContext()
        try {
            var nowMs = 1_000_000L
            var execCount = 0
            val stagedHistory = mutableListOf<PendingOutwardAction>()
            val gate = PhoneActionGate(
                context = ctx,
                source = "chat",
                clock = { nowMs },
                ttlMs = 60_000L
            ) { stagedHistory.add(it) }

            // 1. Double-tap Approve executes once and audits once
            gate.requestApproval(
                kind = OutwardActionKind.SEND_SMS,
                title = "Send SMS",
                recipient = "Mom (+15551234567)",
                content = "Hi",
                irreversible = true,
                irreversibilityLabel = "Irreversible",
                execute = {
                    execCount++
                    "Sent"
                }
            )
            val id1 = stagedHistory.last().id
            assertEquals("Sent", gate.approve(id1))
            assertEquals("Action already processed.", gate.approve(id1))
            assertEquals("Double-tap Approve must execute exactly once", 1, execCount)
            assertEquals(1, PhoneActionAuditLog.readAll(ctx).count { it.outcome == "approved" })

            // 2. Staging a second action replaces the first unacted pending action
            var firstExec = 0
            var secondExec = 0
            gate.requestApproval(
                kind = OutwardActionKind.ADD_CONTACT,
                title = "Add A",
                recipient = "A",
                content = "A",
                irreversible = false,
                irreversibilityLabel = "Add",
                execute = { firstExec++; "Added A" }
            )
            val oldId = stagedHistory.last().id
            gate.requestApproval(
                kind = OutwardActionKind.ADD_CONTACT,
                title = "Add B",
                recipient = "B",
                content = "B",
                irreversible = false,
                irreversibilityLabel = "Add",
                execute = { secondExec++; "Added B" }
            )
            val newId = stagedHistory.last().id
            assertEquals(1, gate.pendingCount())
            assertNull(gate.getPending(oldId))
            assertEquals("Action already processed.", gate.approve(oldId))
            assertEquals(0, firstExec)
            assertEquals("Added B", gate.approve(newId))
            assertEquals(1, secondExec)

            // 3. Expiry prevents execution after TTL
            var expiredExec = 0
            gate.requestApproval(
                kind = OutwardActionKind.DELETE_CONTACT,
                title = "Delete C",
                recipient = "C",
                content = "C",
                irreversible = true,
                irreversibilityLabel = "Irreversible",
                execute = { expiredExec++; "Deleted C" }
            )
            val expId = stagedHistory.last().id
            nowMs += 60_001L
            val expRes = gate.approve(expId)
            assertTrue(expRes.contains("expired", ignoreCase = true))
            assertEquals(0, expiredExec)

            val outcomes = PhoneActionAuditLog.readAll(ctx).map { it.outcome }
            assertEquals(listOf("approved", "replaced", "approved", "expired"), outcomes)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun allOutwardWriteToolsRefuseWhenActionGateMissingAndSpineMatchesChatAndOverlay() {
        val (ctx, dir) = tempContext()
        try {
            val contacts = FakeContactsProvider(listOf(sampleContact("1", "Bob", "555-123-4567")))
            val sms = FakeSmsProvider(
                listOf(SmsRecord("1", "+15551234567", "+15551234567", "Hey", 1_700_000_000_000L, true))
            )
            val perms = FakePermissionChecker()

            val contactsNoGate = ContactsTools(ctx, TurnGuard(), actionGate = null, contactsProvider = contacts, permissionChecker = perms)
            val smsNoGate = SmsTools(ctx, TurnGuard(), actionGate = null, smsProvider = sms, contactsProvider = contacts, permissionChecker = perms)
            val gmailNoGate = GmailTools(ctx, TurnGuard(), actionGate = null)
            val calNoGate = CalendarTools(ctx, turnGuard = TurnGuard(), actionGate = null)
            val alarmNoGate = AlarmTools(ctx, TurnGuard(), actionGate = null)
            val remNoGate = ReminderTools(ctx, TurnGuard(), actionGate = null)
            val notesNoGate = SamsungNotesTools(ctx, TurnGuard(), actionGate = null)

            // Seed a real reminder so cancelReminder reaches the gate check
            ReminderStore.add(ctx, ReminderItem(555L, "Check roof", System.currentTimeMillis() + 3_600_000L))

            assertTrue(contactsNoGate.addContact("New", "555-999-0000", "", "").startsWith("Approval gate unavailable:"))
            assertTrue(contactsNoGate.editContact("1", "Bobby", "", "", "").startsWith("Approval gate unavailable:"))
            assertTrue(contactsNoGate.deleteContact("1").startsWith("Approval gate unavailable:"))
            assertTrue(smsNoGate.sendTextMessage("Bob", "Hi").startsWith("Approval gate unavailable:"))
            assertTrue(smsNoGate.deleteSms("1").startsWith("Approval gate unavailable:"))
            assertTrue(gmailNoGate.composeEmail("a@b.com", "Subj", "Body").startsWith("Approval gate unavailable:"))
            assertTrue(calNoGate.calendarAdd("Job", "2099-01-15 10:00", 60, "").startsWith("Approval gate unavailable:"))
            assertTrue(alarmNoGate.setAlarm("07:00", "Wake", "").startsWith("Approval gate unavailable:"))
            assertTrue(alarmNoGate.dismissAlarm("Wake").startsWith("Approval gate unavailable:"))
            assertTrue(alarmNoGate.setTimer(60, "Tea").startsWith("Approval gate unavailable:"))
            assertTrue(remNoGate.addReminder("Pay bill", "2099-01-15 10:00").startsWith("Approval gate unavailable:"))
            assertTrue(remNoGate.cancelReminder("555").startsWith("Approval gate unavailable:"))
            assertTrue(notesNoGate.saveToSamsungNotes("Title", "Body").startsWith("Approval gate unavailable:"))

            assertEquals(0, contacts.insertCalls)
            assertEquals(0, contacts.updateCalls)
            assertEquals(0, contacts.deleteCalls)
            assertTrue(sms.sentSms.isEmpty())
            assertTrue(sms.deletedIds.isEmpty())
            assertEquals("Unapproved cancelReminder must NOT remove stored reminder", 1, ReminderStore.getAll(ctx).size)

            // Shared PhoneToolsSpine builds identical tool sets for chat and overlay
            val chatGate = PhoneActionGate(ctx, source = "chat")
            val overlayGate = PhoneActionGate(ctx, source = "overlay")
            val gated = setOf(GatedTool.CONTACTS, GatedTool.PHONE)
            val chatSets = PhoneToolsSpine.buildContactsAndPhoneToolSets(ctx, gated, TurnGuard(), chatGate, contactsProvider = contacts, smsProvider = sms, permissionChecker = perms)
            val overlaySets = PhoneToolsSpine.buildContactsAndPhoneToolSets(ctx, gated, TurnGuard(), overlayGate, contactsProvider = contacts, smsProvider = sms, permissionChecker = perms)
            assertEquals(
                chatSets.map { it::class.java.simpleName },
                overlaySets.map { it::class.java.simpleName }
            )
            assertEquals(
                listOf("ContactsTools", "SmsTools", "GmailTools", "CalendarTools", "AlarmTools", "ReminderTools", "SamsungNotesTools"),
                chatSets.map { it::class.java.simpleName }
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun toolGatePromptHonestyAndReplyGuardHandleToggleOffAndMissingPermissions() {
        val enabledProfile = ProfileEntity(
            id = "general",
            name = "Chat",
            systemPrompt = AssistantPromptAssembler.DEFAULT_PERSONALITY_PROMPT,
            createdAt = 1L,
            toolsEnabled = true,
            contactsEnabled = true,
            phoneToolsEnabled = true
        )
        val contactsOffProfile = enabledProfile.copy(contactsEnabled = false)

        // Expanded ToolGate triggers
        listOf(
            "list my contacts",
            "read my recent texts",
            "any texts from Mom",
            "delete that SMS",
            "add John to my contacts",
            "edit Bob's phone number",
            "delete contact Alice",
            "can you read my texts?"
        ).forEach { msg ->
            assertTrue("Expected hasContactsOrSmsIntent for '$msg'", ToolGate.hasContactsOrSmsIntent(msg))
            assertTrue("Expected GatedTool.CONTACTS for '$msg'", GatedTool.CONTACTS in ToolGate.selectTools(msg, enabledProfile))
            assertFalse("Toggle off must block GatedTool.CONTACTS for '$msg'", GatedTool.CONTACTS in ToolGate.selectTools(msg, contactsOffProfile))
        }

        // Toggle-off prompt honesty (both main chat & overlay via OverlayAgentController)
        val toggleOffCaps = PhoneCapabilitySnapshot(
            contactsToggleOn = false,
            phoneToolsToggleOn = true,
            hasReadContacts = true,
            hasWriteContacts = true,
            hasReadSms = true,
            hasSendSms = true
        )
        val toggleOffPrompt = AssistantPromptAssembler.assemble(
            gatedTools = ToolGate.selectTools("list my contacts", contactsOffProfile),
            phoneCapabilities = toggleOffCaps,
            contactsOrSmsIntent = ToolGate.hasContactsOrSmsIntent("list my contacts")
        )
        assertTrue(toggleOffPrompt.contains("Contacts & Messaging toggle is currently OFF"))
        assertTrue(toggleOffPrompt.contains("never claim you have no access to phone data"))

        val overlayToggleOff = OverlayAgentController.planTurn(
            userMessage = "read my recent texts",
            profile = contactsOffProfile,
            phoneCapabilities = toggleOffCaps
        )
        assertTrue(overlayToggleOff.systemPrompt.contains("Contacts & Messaging toggle is currently OFF"))

        // Toggle-on + missing permissions prompt lists exact missing permissions & real tools
        val missingPermsCaps = PhoneCapabilitySnapshot(
            contactsToggleOn = true,
            phoneToolsToggleOn = true,
            hasReadContacts = false,
            hasWriteContacts = false,
            hasReadSms = true,
            hasSendSms = false
        )
        val missingPermsPrompt = AssistantPromptAssembler.assemble(
            gatedTools = setOf(GatedTool.CONTACTS),
            phoneCapabilities = missingPermsCaps,
            contactsOrSmsIntent = true
        )
        assertTrue(missingPermsPrompt.contains("listContacts, readContact, searchContacts, listSms, readSms"))
        assertTrue(missingPermsPrompt.contains("addContact, editContact"))
        assertTrue(missingPermsPrompt.contains("READ_CONTACTS, WRITE_CONTACTS, SEND_SMS"))
        assertFalse(missingPermsPrompt.contains("READ_SMS,"))

        // ChatReplyGuard treats approval/permission/limit statuses as OK (no tool-stripping retry)
        assertEquals(ToolCallStatus.OK, ChatReplyGuard.classifyToolResult("sms", "AWAITING_USER_APPROVAL: Prepared Send SMS").status)
        assertEquals(ToolCallStatus.OK, ChatReplyGuard.classifyToolResult("contacts", "PERMISSION_REQUIRED: android.permission.READ_CONTACTS").status)
        assertEquals(ToolCallStatus.OK, ChatReplyGuard.classifyToolResult("sms", "ANDROID_LIMITATION: Android restricts deleting SMS").status)
        assertEquals(ToolCallStatus.OK, ChatReplyGuard.classifyToolResult("contacts", "Duplicate phone number: +15551234567").status)
    }

    @Test
    fun turnGuardWebTaintBlocksAllNewPhoneWriteToolsAndAuditsBlocked() {
        val (ctx, dir) = tempContext()
        try {
            val guard = TurnGuard().apply { isWebSearchTurn = true }
            val gate = PhoneActionGate(ctx, source = "chat")
            val contacts = FakeContactsProvider(listOf(sampleContact("1", "Bob", "555-123-4567")))
            val sms = FakeSmsProvider(
                listOf(SmsRecord("1", "+15551234567", "+15551234567", "Hey", 1_700_000_000_000L, true))
            )
            val perms = FakePermissionChecker()
            ReminderStore.add(ctx, ReminderItem(777L, "Test", System.currentTimeMillis() + 3_600_000L))

            val contactsTools = ContactsTools(ctx, guard, actionGate = gate, contactsProvider = contacts, permissionChecker = perms)
            val smsTools = SmsTools(ctx, guard, actionGate = gate, smsProvider = sms, contactsProvider = contacts, permissionChecker = perms)
            val alarmTools = AlarmTools(ctx, guard, actionGate = gate)
            val reminderTools = ReminderTools(ctx, guard, actionGate = gate)

            assertTrue(contactsTools.addContact("New", "555-999-0000", "", "").startsWith("Refused:"))
            assertTrue(contactsTools.editContact("1", "Bobby", "", "", "").startsWith("Refused:"))
            assertTrue(contactsTools.deleteContact("1").startsWith("Refused:"))
            assertTrue(smsTools.deleteSms("1").startsWith("Refused:"))
            assertTrue(alarmTools.dismissAlarm("Wake").startsWith("Refused:"))
            assertTrue(reminderTools.cancelReminder("777").startsWith("Refused:"))

            assertEquals(0, gate.pendingCount())
            val entries = PhoneActionAuditLog.readAll(ctx)
            assertEquals(6, entries.size)
            assertTrue(entries.all { it.outcome == "blocked" })
        } finally {
            dir.deleteRecursively()
        }
    }
}
