package com.dmgallery.campfire.nudge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventMatcherTest {
    @Test
    fun matchesWholeWordsAndCalendarFilter() {
        val keywords = EventMatcher.DEFAULT_KEYWORDS
        assertTrue(EventMatcher.matches("Team Meeting", keywords, 1L, null))
        assertTrue(EventMatcher.matches("Dentist appointment at 2", keywords, 1L, setOf(1L, 2L)))
        assertFalse(EventMatcher.matches("Greetings from Bob", keywords, 1L, null))
        assertFalse(EventMatcher.matches("Team Meeting", keywords, 3L, setOf(1L, 2L)))
        assertFalse(EventMatcher.matches("", keywords, 1L, null))
    }
}
