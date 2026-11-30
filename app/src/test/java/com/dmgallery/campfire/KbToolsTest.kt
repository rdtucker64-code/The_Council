package com.dmgallery.campfire

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class FakeKbEntryDao : KbEntryDao {
    val entries = mutableListOf<KbEntryEntity>()

    override fun observeForKb(kbId: String): Flow<List<KbEntryEntity>> = emptyFlow()

    override suspend fun getAllForKb(kbId: String): List<KbEntryEntity> {
        return entries.filter { it.kbId == kbId }.sortedByDescending { it.updatedAt }
    }

    override suspend fun getById(id: String, kbId: String): KbEntryEntity? {
        return entries.firstOrNull { it.id == id && it.kbId == kbId }
    }

    override suspend fun getPinned(kbId: String): List<KbEntryEntity> {
        return entries.filter { it.kbId == kbId && it.pinned }
    }

    override suspend fun search(kbId: String, pattern: String, limit: Int): List<KbEntryEntity> {
        val query = pattern.trim('%').lowercase()
        return entries.filter {
            it.kbId == kbId && (it.title.lowercase().contains(query) || it.topic.lowercase().contains(query) || it.content.lowercase().contains(query))
        }.sortedByDescending { it.updatedAt }.take(limit)
    }

    override suspend fun save(entry: KbEntryEntity) {
        val idx = entries.indexOfFirst { it.id == entry.id }
        if (idx >= 0) {
            entries[idx] = entry
        } else {
            entries.add(entry)
        }
    }

    override suspend fun delete(id: String, kbId: String) {
        entries.removeAll { it.id == id && it.kbId == kbId }
    }

    override suspend fun deleteAllForKb(kbId: String) {
        entries.removeAll { it.kbId == kbId }
    }
}

class KbToolsTest {

    @Test
    fun testUpsertCreateAndMerge() {
        val dao = FakeKbEntryDao()
        val kbId = "test_kb"

        // 1. Create a note
        val (ok1, title1) = KbTools.upsertNote(
            dao = dao,
            kbId = kbId,
            rawCategory = "User Vehicles",
            rawTitle = "Truck",
            facts = "Model: F-150\nNeeds: muffler repair"
        )
        assertTrue(ok1)
        assertEquals("Truck", title1)

        val note1 = runBlocking { dao.getAllForKb(kbId).first() }
        assertEquals("User Vehicles", note1.topic)
        assertEquals("Truck", note1.title)
        assertTrue(note1.content.contains("Model: F-150"))
        assertTrue(note1.content.contains("Needs: muffler repair"))

        // 2. Update existing note with new facts (same title & category, case-insensitive)
        val (ok2, title2) = KbTools.upsertNote(
            dao = dao,
            kbId = kbId,
            rawCategory = "user vehicles",
            rawTitle = "truck",
            facts = "Needs: muffler fixed\nMileage: 120000"
        )
        assertTrue(ok2)
        assertEquals("Truck", title2)

        val allNotes = runBlocking { dao.getAllForKb(kbId) }
        assertEquals(1, allNotes.size) // Not duplicated!

        val updated = allNotes.first()
        assertTrue(updated.content.contains("Model: F-150")) // Preserved
        assertTrue(updated.content.contains("Needs: muffler fixed")) // Overwritten
        assertTrue(updated.content.contains("Mileage: 120000")) // Added
    }

    @Test
    fun testCategoryValidationFallback() {
        val dao = FakeKbEntryDao()
        val kbId = "test_kb"

        val (ok, _) = KbTools.upsertNote(
            dao = dao,
            kbId = kbId,
            rawCategory = "Random Unknown Category",
            rawTitle = "My Hobby",
            facts = "Activity: Woodworking"
        )
        assertTrue(ok)

        val note = runBlocking { dao.getAllForKb(kbId).first() }
        assertEquals("User Info", note.topic) // Falls back to User Info
    }

    @Test
    fun testKbList() {
        val dao = FakeKbEntryDao()
        val kbId = "test_kb"

        KbTools.upsertNote(dao, kbId, "To Do", "Fix faucet", "Location: Kitchen")
        KbTools.upsertNote(dao, kbId, "To Do", "Change oil", "Vehicle: Truck")

        val tools = KbTools(kbId, dao)
        val listResult = tools.kbList("To Do")

        assertTrue(listResult.contains("Notes in To Do:"))
        assertTrue(listResult.contains("Fix faucet"))
        assertTrue(listResult.contains("Change oil"))
    }

    @Test
    fun testKbRenameAndSectionEdit() {
        val dao = FakeKbEntryDao()
        val kbId = "test_kb"
        val tools = KbTools(kbId, dao)

        val saveRes = tools.kbSaveNote(
            title = "Front wall framing progress",
            category = "User Projects",
            content = "## Progress\n- Framed front wall"
        )
        assertTrue(saveRes.contains("Saved note"))

        val editRes = tools.kbEditNote(
            title = "Front wall framing progress",
            section = "Overview",
            contentToAppendOrUpdate = "New house build for Joel"
        )
        assertTrue(editRes.contains("Updated note"))

        val renameRes = tools.kbRenameNote(
            currentTitle = "Front wall framing progress",
            newTitle = "Joel's House – New Build",
            category = ""
        )
        assertTrue(renameRes.contains("Renamed note"))

        val note = runBlocking { dao.getAllForKb(kbId).first() }
        assertEquals("Joel's House – New Build", note.title)
        assertEquals("user", KbNotes.getTitleSource(note))
        assertTrue(note.content.contains("## Overview"))
        assertTrue(note.content.contains("- New house build for Joel"))
        assertTrue(note.content.contains("## Progress"))
    }

    @Test
    fun testDateTimeFormat() {
        val dtTool = DateTimeTools()
        val dtStr = dtTool.getDateTime()
        assertNotNull(dtStr)

        // Verify it parses with DateTimeFormatter
        val formatter = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy, h:mm a (VV)", Locale.ENGLISH)
        val parsed = ZonedDateTime.parse(dtStr, formatter)
        assertNotNull(parsed)
    }
}
