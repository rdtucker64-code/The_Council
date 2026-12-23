package com.dmgallery.campfire.nudge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NudgeCopyTest {
    private val banned = listOf(
        "miss",
        "streak",
        "haven't",
        "been a while",
        "lonely",
        "don't forget",
        "you should",
        "waiting",
        "guilt",
        "fading"
    )

    @Test
    fun allTemplatesRespectToneAndLength() {
        val messages = listOf(
            NudgeCopy.chess(),
            NudgeCopy.dnd("Curse of Strahd"),
            NudgeCopy.dnd(""),
            NudgeCopy.calendarEvent("Quarterly Architecture Review and Planning Session"),
            NudgeCopy.projectReminder("3D Printer", "CoreXY hot end mount"),
            NudgeCopy.projectReminder("Shed", ""),
            NudgeCopy.freeDay("Oil change")
        )

        for (m in messages) {
            val combined = "${m.title} ${m.body}".lowercase()
            for (word in banned) {
                assertFalse("Banned word '$word' found in: $combined", combined.contains(word))
            }
            assertTrue(m.title.isNotBlank())
            assertTrue(m.body.isNotBlank())
            assertTrue(m.body.length <= 150)
        }
    }
}
