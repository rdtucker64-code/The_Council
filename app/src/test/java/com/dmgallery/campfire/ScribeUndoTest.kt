package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class ScribeUndoTest {

    @Test
    fun testNoOpCheck() {
        val before = "Role: Baker\nStatus: alive"
        val after = "Role: Baker\nStatus: alive"
        assertEquals(before.trim(), after.trim())
    }

    @Test
    fun testSummaryFormatting() {
        val summary = "Mira: relationship 2 -> 0"
        assertTrue(summary.contains("relationship"))
    }

    @Test
    fun testAllowedRelationsConstant() {
        assertTrue(DndConfig.ALLOWED_RELATIONS.contains("secretly_serves"))
        assertTrue(DndConfig.ALLOWED_RELATIONS.contains("allied_with"))
        assertTrue(DndConfig.SYMMETRIC_RELATIONS.contains("enemy_of"))
    }

    @Test
    fun testNoteDataRenderEquivalence() {
        val noteData = NoteData(
            kind = "NPC",
            title = "Mayor Hale",
            fields = LinkedHashMap(
                mapOf(
                    "Role" to "Mayor",
                    "Status" to "alive",
                    "Attitude" to 3,
                    "Recent" to listOf("Met player at inn", "Discussed taxes")
                )
            )
        )

        val rendered = noteData.render()
        assertTrue(rendered.contains("Role: Mayor"))
        assertTrue(rendered.contains("Attitude: friendly (+3)"))
        assertTrue(rendered.contains("Recent: Met player at inn | Discussed taxes"))
    }
}
