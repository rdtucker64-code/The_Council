package com.dmgallery.campfire.nudge

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

enum class NudgeType(val prefKey: String, val label: String) {
    CHESS("chess", "Chess"),
    DND("dnd", "D&D"),
    CALENDAR("calendar", "Calendar"),
    PROJECT("project", "Projects"),
    FREE_DAY("free_day", "Free-day suggestions")
}

data class NudgeSettings(
    val enabled: Boolean = false,
    val quietStartMin: Int = 22 * 60,
    val quietEndMin: Int = 8 * 60,
    val dailyCap: Int = 2,
    val mutedTypes: Set<NudgeType> = emptySet(),
    val typeSnoozedUntil: Map<NudgeType, Long> = emptyMap()
)

data class SourceState(
    val ignoredCount: Int = 0,
    val lastSentAt: Long? = null,
    val snoozedUntil: Long? = null,
    val muted: Boolean = false
)

data class Candidate(
    val type: NudgeType,
    val targetId: String?,
    val countsTowardCap: Boolean,
    val atMillis: Long,
    val baseIntervalMs: Long = 24L * 60 * 60 * 1000
)

sealed interface Verdict {
    data object Allow : Verdict
    data class Deny(val reason: String, val retryAt: Long? = null) : Verdict
}

object NudgePolicy {
    const val BACKOFF_THRESHOLD = 3
    const val SILENCE_THRESHOLD = 6
    const val MAX_BACKOFF_MS = 14L * 24 * 60 * 60 * 1000

    fun evaluate(
        candidate: Candidate,
        settings: NudgeSettings,
        source: SourceState,
        sentTodayCount: Int,
        zone: ZoneId = ZoneId.systemDefault()
    ): Verdict {
        if (!settings.enabled) {
            return Verdict.Deny("master_disabled")
        }
        if (candidate.type in settings.mutedTypes) {
            return Verdict.Deny("type_muted")
        }
        if (source.muted) {
            return Verdict.Deny("source_muted")
        }

        val now = candidate.atMillis
        val typeSnooze = settings.typeSnoozedUntil[candidate.type] ?: 0L
        if (typeSnooze > now) {
            return Verdict.Deny("type_snoozed")
        }
        val sourceSnooze = source.snoozedUntil ?: 0L
        if (sourceSnooze > now) {
            return Verdict.Deny("source_snoozed")
        }

        if (isInQuietHours(now, settings.quietStartMin, settings.quietEndMin, zone)) {
            val retryAt = nextAllowedAfterQuiet(now, settings, zone)
            return Verdict.Deny("quiet_hours", retryAt = retryAt)
        }

        if (candidate.countsTowardCap && sentTodayCount >= settings.dailyCap) {
            return Verdict.Deny("daily_cap")
        }

        if (source.ignoredCount >= SILENCE_THRESHOLD) {
            return Verdict.Deny("backoff_silent")
        }

        val requiredInterval = backoffIntervalMs(candidate.baseIntervalMs, source.ignoredCount)
            ?: return Verdict.Deny("backoff_silent")

        val lastSent = source.lastSentAt
        if (source.ignoredCount >= BACKOFF_THRESHOLD && lastSent != null && lastSent > 0L) {
            val elapsed = now - lastSent
            if (elapsed < requiredInterval) {
                return Verdict.Deny("backoff_cooldown")
            }
        }

        return Verdict.Allow
    }

    /**
     * Returns the required minimum interval between nudges for [ignoredCount],
     * or `null` if the source has reached [SILENCE_THRESHOLD] and should stay silent.
     */
    fun backoffIntervalMs(baseMs: Long, ignoredCount: Int): Long? {
        if (ignoredCount >= SILENCE_THRESHOLD) return null
        if (ignoredCount < BACKOFF_THRESHOLD) return baseMs.coerceAtLeast(0L)
        val doublings = (ignoredCount - BACKOFF_THRESHOLD + 1).coerceAtMost(10)
        var interval = baseMs.coerceAtLeast(1L)
        repeat(doublings) {
            interval = (interval * 2L).coerceAtMost(MAX_BACKOFF_MS)
        }
        return interval.coerceAtMost(MAX_BACKOFF_MS)
    }

    fun isInQuietHours(
        atMillis: Long,
        quietStartMin: Int,
        quietEndMin: Int,
        zone: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        if (quietStartMin == quietEndMin) return false
        val zdt = Instant.ofEpochMilli(atMillis).atZone(zone)
        val minuteOfDay = zdt.hour * 60 + zdt.minute
        return if (quietStartMin < quietEndMin) {
            minuteOfDay in quietStartMin until quietEndMin
        } else {
            minuteOfDay >= quietStartMin || minuteOfDay < quietEndMin
        }
    }

    fun nextAllowedAfterQuiet(
        atMillis: Long,
        settings: NudgeSettings,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long {
        if (!isInQuietHours(atMillis, settings.quietStartMin, settings.quietEndMin, zone)) {
            return atMillis
        }
        val zdt = Instant.ofEpochMilli(atMillis).atZone(zone)
        val endHour = (settings.quietEndMin / 60).coerceIn(0, 23)
        val endMin = (settings.quietEndMin % 60).coerceIn(0, 59)
        val endTime = LocalTime.of(endHour, endMin)

        var target = ZonedDateTime.of(zdt.toLocalDate(), endTime, zone)
        if (!target.isAfter(zdt)) {
            target = target.plusDays(1)
        }
        return target.toInstant().toEpochMilli()
    }
}
