package com.dmgallery.campfire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PhoneToolsTest {

    @Test
    fun testReminderItemSerialization() {
        val item1 = ReminderItem(1001L, "Pick up dry cleaning", System.currentTimeMillis() + 3600000)
        val item2 = ReminderItem(1002L, "Call dentist", System.currentTimeMillis() + 7200000)

        val tempDir = File(System.getProperty("java.io.tmpdir"), "campfire_test_${System.currentTimeMillis()}")
        tempDir.mkdirs()

        val dummyContext = object : android.content.ContextWrapper(null) {
            override fun getFilesDir(): File = tempDir
        }

        ReminderStore.saveAll(dummyContext, listOf(item1, item2))
        val loaded = ReminderStore.getAll(dummyContext)

        assertEquals(2, loaded.size)
        assertEquals("Pick up dry cleaning", loaded[0].title)
        assertEquals("Call dentist", loaded[1].title)

        ReminderStore.remove(dummyContext, 1001L)
        val remaining = ReminderStore.getAll(dummyContext)
        assertEquals(1, remaining.size)
        assertEquals("Call dentist", remaining[0].title)

        tempDir.deleteRecursively()
    }

    @Test
    fun testTurnGuardRefusalText() {
        val guard = TurnGuard()
        guard.isWebSearchTurn = true

        val alarmTools = AlarmTools(context = object : android.content.ContextWrapper(null) {}, turnGuard = guard)
        val alarmResult = alarmTools.setAlarm("07:30", "Work", "")
        assertTrue(alarmResult.startsWith("Refused:"))

        val timerResult = alarmTools.setTimer(300, "Eggs")
        assertTrue(timerResult.startsWith("Refused:"))

        val reminderTools = ReminderTools(context = object : android.content.ContextWrapper(null) {}, turnGuard = guard)
        val reminderResult = reminderTools.addReminder("Meeting", "2026-11-03 14:30")
        assertTrue(reminderResult.startsWith("Refused:"))

        val samsungNotesTools = SamsungNotesTools(context = object : android.content.ContextWrapper(null) {}, turnGuard = guard)
        val notesResult = samsungNotesTools.saveToSamsungNotes("Title", "Body")
        assertTrue(notesResult.startsWith("Refused:"))

        val cancelInvalid = reminderTools.cancelReminder("abc")
        assertTrue(cancelInvalid.startsWith("Invalid reminder ID"))

        val cancelNotFound = reminderTools.cancelReminder("9999999")
        assertEquals("No reminder found with ID 9999999.", cancelNotFound)

        val calendarTools = CalendarTools(context = object : android.content.ContextWrapper(null) {}, turnGuard = guard)
        val calendarResult = calendarTools.calendarAdd("Inspect roof", "2027-01-15 10:00", 60, "Main St")
        assertTrue("CalendarTools.calendarAdd must refuse when TurnGuard web search fired", calendarResult.startsWith("Refused:"))
    }
}
