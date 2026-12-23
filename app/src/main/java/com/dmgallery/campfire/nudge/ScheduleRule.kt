package com.dmgallery.campfire.nudge

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/**
 * Schedule rule for a personal project reminder.
 *
 * @param dayOfWeek ISO day of week (1 = Monday .. 7 = Sunday), or null for every day.
 * @param minuteOfDay Minutes since local midnight (0..1439).
 * @param repeat Whether the reminder repeats after firing.
 */
data class ScheduleRule(
    val dayOfWeek: Int?,
    val minuteOfDay: Int,
    val repeat: Boolean
) {
    fun nextOccurrence(after: Instant, zone: ZoneId = ZoneId.systemDefault()): Instant {
        val clampedMin = minuteOfDay.coerceIn(0, 23 * 60 + 59)
        val targetTime = LocalTime.of(clampedMin / 60, clampedMin % 60)
        val nowZdt = after.atZone(zone)

        var candidate = ZonedDateTime.of(nowZdt.toLocalDate(), targetTime, zone)

        if (dayOfWeek != null) {
            val dow = DayOfWeek.of(dayOfWeek.coerceIn(1, 7))
            candidate = candidate.with(TemporalAdjusters.nextOrSame(dow))
            if (!candidate.isAfter(nowZdt)) {
                candidate = candidate.plusWeeks(1)
            }
        } else {
            if (!candidate.isAfter(nowZdt)) {
                candidate = candidate.plusDays(1)
            }
        }
        return candidate.toInstant()
    }
}
