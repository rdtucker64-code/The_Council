package com.dmgallery.campfire.nudge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class NudgePolicyTest {
    private val zone = ZoneId.of("America/New_York")

    private fun millisAt(year: Int, month: Int, day: Int, hour: Int, min: Int): Long =
        ZonedDateTime.of(year, month, day, hour, min, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun masterDisabledDenies() {
        val v = NudgePolicy.evaluate(
            Candidate(NudgeType.CHESS, null, true, millisAt(2026, 11, 15, 14, 0)),
            NudgeSettings(enabled = false),
            SourceState(),
            0,
            zone
        )
        assertEquals(Verdict.Deny("master_disabled"), v)
    }

    @Test
    fun quietHoursWrapMidnightAndReturnRetryAt8Am() {
        val settings = NudgeSettings(enabled = true, quietStartMin = 22 * 60, quietEndMin = 8 * 60)

        val lateNight = millisAt(2026, 11, 15, 23, 30)
        val v1 = NudgePolicy.evaluate(
            Candidate(NudgeType.CHESS, null, true, lateNight),
            settings,
            SourceState(),
            0,
            zone
        )
        assertTrue(v1 is Verdict.Deny)
        assertEquals("quiet_hours", (v1 as Verdict.Deny).reason)
        assertEquals(millisAt(2026, 11, 16, 8, 0), v1.retryAt)

        val earlyMorning = millisAt(2026, 11, 16, 7, 15)
        val v2 = NudgePolicy.evaluate(
            Candidate(NudgeType.CHESS, null, true, earlyMorning),
            settings,
            SourceState(),
            0,
            zone
        )
        assertTrue(v2 is Verdict.Deny)
        assertEquals(millisAt(2026, 11, 16, 8, 0), (v2 as Verdict.Deny).retryAt)

        val atEight = millisAt(2026, 11, 16, 8, 0)
        val v3 = NudgePolicy.evaluate(
            Candidate(NudgeType.CHESS, null, true, atEight),
            settings,
            SourceState(),
            0,
            zone
        )
        assertEquals(Verdict.Allow, v3)
    }

    @Test
    fun dailyCapAppliesOnlyWhenCountsTowardCap() {
        val settings = NudgeSettings(enabled = true, dailyCap = 2)
        val noon = millisAt(2026, 11, 15, 12, 0)

        val capped = NudgePolicy.evaluate(
            Candidate(NudgeType.FREE_DAY, "t1", countsTowardCap = true, atMillis = noon),
            settings,
            SourceState(),
            sentTodayCount = 2,
            zone = zone
        )
        assertEquals(Verdict.Deny("daily_cap"), capped)

        val uncapped = NudgePolicy.evaluate(
            Candidate(NudgeType.CALENDAR, "e1", countsTowardCap = false, atMillis = noon),
            settings,
            SourceState(),
            sentTodayCount = 2,
            zone = zone
        )
        assertEquals(Verdict.Allow, uncapped)
    }

    @Test
    fun muteAndSnoozeDeny() {
        val noon = millisAt(2026, 11, 15, 12, 0)
        val mutedType = NudgePolicy.evaluate(
            Candidate(NudgeType.DND, "c1", true, noon),
            NudgeSettings(enabled = true, mutedTypes = setOf(NudgeType.DND)),
            SourceState(),
            0,
            zone
        )
        assertEquals(Verdict.Deny("type_muted"), mutedType)

        val mutedSource = NudgePolicy.evaluate(
            Candidate(NudgeType.PROJECT, "p1", false, noon),
            NudgeSettings(enabled = true),
            SourceState(muted = true),
            0,
            zone
        )
        assertEquals(Verdict.Deny("source_muted"), mutedSource)

        val snoozedSource = NudgePolicy.evaluate(
            Candidate(NudgeType.PROJECT, "p1", false, noon),
            NudgeSettings(enabled = true),
            SourceState(snoozedUntil = noon + 60_000L),
            0,
            zone
        )
        assertEquals(Verdict.Deny("source_snoozed"), snoozedSource)
    }

    @Test
    fun backoffDoublesCapsAt14DaysAndSilencesAt6() {
        val dayMs = 24L * 60 * 60 * 1000
        assertEquals(dayMs, NudgePolicy.backoffIntervalMs(dayMs, 0))
        assertEquals(dayMs, NudgePolicy.backoffIntervalMs(dayMs, 2))
        assertEquals(2 * dayMs, NudgePolicy.backoffIntervalMs(dayMs, 3))
        assertEquals(4 * dayMs, NudgePolicy.backoffIntervalMs(dayMs, 4))
        assertEquals(8 * dayMs, NudgePolicy.backoffIntervalMs(dayMs, 5))
        assertNull(NudgePolicy.backoffIntervalMs(dayMs, 6))

        val weekMs = 7 * dayMs
        assertEquals(14 * dayMs, NudgePolicy.backoffIntervalMs(weekMs, 5))

        val now = millisAt(2026, 11, 15, 12, 0)
        val inCooldown = NudgePolicy.evaluate(
            Candidate(NudgeType.PROJECT, "p1", false, now, baseIntervalMs = dayMs),
            NudgeSettings(enabled = true),
            SourceState(ignoredCount = 3, lastSentAt = now - dayMs),
            0,
            zone
        )
        assertEquals(Verdict.Deny("backoff_cooldown"), inCooldown)

        val silent = NudgePolicy.evaluate(
            Candidate(NudgeType.PROJECT, "p1", false, now, baseIntervalMs = dayMs),
            NudgeSettings(enabled = true),
            SourceState(ignoredCount = 6, lastSentAt = now - 30 * dayMs),
            0,
            zone
        )
        assertEquals(Verdict.Deny("backoff_silent"), silent)
    }
}
