package com.dmgallery.campfire.nudge

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduleRuleTest {
    private val zone = ZoneId.of("America/New_York")

    @Test
    fun saturday6pmFromFridayAndSaturday() {
        val rule = ScheduleRule(dayOfWeek = 6, minuteOfDay = 18 * 60, repeat = true)

        val friday = ZonedDateTime.of(2026, 11, 13, 10, 0, 0, 0, zone).toInstant()
        val expectedSat = ZonedDateTime.of(2026, 11, 14, 18, 0, 0, 0, zone).toInstant()
        assertEquals(expectedSat, rule.nextOccurrence(friday, zone))

        val saturdayBefore = ZonedDateTime.of(2026, 11, 14, 17, 59, 0, 0, zone).toInstant()
        assertEquals(expectedSat, rule.nextOccurrence(saturdayBefore, zone))

        val saturdayAfter = ZonedDateTime.of(2026, 11, 14, 18, 1, 0, 0, zone).toInstant()
        val nextSat = ZonedDateTime.of(2026, 11, 21, 18, 0, 0, 0, zone).toInstant()
        assertEquals(nextSat, rule.nextOccurrence(saturdayAfter, zone))
    }

    @Test
    fun dailyRuleAndDstTransition() {
        val rule = ScheduleRule(dayOfWeek = null, minuteOfDay = 9 * 60, repeat = true)
        // Nov 1, 2026 is US DST fall-back at 02:00
        val oct31Night = ZonedDateTime.of(2026, 10, 31, 22, 0, 0, 0, zone).toInstant()
        val expected = ZonedDateTime.of(2026, 11, 1, 9, 0, 0, 0, zone).toInstant()
        assertEquals(expected, rule.nextOccurrence(oct31Night, zone))
    }
}
