package com.dmgallery.campfire.nudge

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.dmgallery.campfire.DatabaseProvider
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

class DailyPlanWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_EXPECTED_AT = "expected_at"
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val WEEK_MS = 7L * DAY_MS
    }

    override suspend fun doWork(): Result {
        val now = System.currentTimeMillis()
        val expectedAt = inputData.getLong(KEY_EXPECTED_AT, 0L)
        if (expectedAt > 0L) {
            NudgePrefs.recordWorkerRun(applicationContext, "DailyPlanWorker", expectedAt, now)
        }

        val settings = NudgePrefs.loadSettings(applicationContext)
        if (!settings.enabled) return Result.success()

        val db = DatabaseProvider.get(applicationContext)
        db.nudgeLogDao().pruneBefore(now - 60L * DAY_MS)

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        var scheduledCalendarToday = false

        // 1. Calendar encouragement + Free-day detection
        if (CalendarReader.hasCalendarPermission(applicationContext)) {
            val instances = CalendarReader.todayInstances(applicationContext, zone)
            val enabledCals = NudgePrefs.getEnabledCalendarIds(applicationContext)
            val keywords = NudgePrefs.getCalendarKeywords(applicationContext)

            if (NudgeType.CALENDAR !in settings.mutedTypes) {
                val matching = instances.filter { ev ->
                    !ev.allDay &&
                        ev.beginMillis > now &&
                        EventMatcher.matches(ev.title, keywords, ev.calendarId, enabledCals)
                }.take(2)

                for (ev in matching) {
                    val desired = maxOf(
                        now + 60_000L,
                        ev.beginMillis - 90L * 60 * 1000
                    )
                    val allowedAt = NudgePolicy.nextAllowedAfterQuiet(desired, settings, zone)
                    if (allowedAt < ev.beginMillis) {
                        val copy = NudgeCopy.calendarEvent(ev.title)
                        enqueueDelivery(
                            uniqueName = "cal_${today}_${ev.eventId}",
                            type = NudgeType.CALENDAR,
                            sourceKey = "CALENDAR:${ev.eventId}",
                            targetId = ev.eventId.toString(),
                            message = copy,
                            countsTowardCap = false,
                            deliverAtMillis = allowedAt,
                            nowMillis = now,
                            eventEndMs = ev.beginMillis
                        )
                        scheduledCalendarToday = true
                    }
                }
            }

            // Free-day suggestion if no timed busy events today
            val hasTimedBusyEvent = instances.any { ev ->
                !ev.allDay && (enabledCals == null || ev.calendarId in enabledCals)
            }
            if (!hasTimedBusyEvent && !scheduledCalendarToday && NudgeType.FREE_DAY !in settings.mutedTypes) {
                val todo = db.todoItemDao().pickNextCandidate(now)
                if (todo != null) {
                    val tenAm = ZonedDateTime.of(today, LocalTime.of(10, 0), zone).toInstant().toEpochMilli()
                    val desired = maxOf(now + 60_000L, tenAm)
                    val allowedAt = NudgePolicy.nextAllowedAfterQuiet(desired, settings, zone)
                    val copy = NudgeCopy.freeDay(todo.text)
                    enqueueDelivery(
                        uniqueName = "freeday_$today",
                        type = NudgeType.FREE_DAY,
                        sourceKey = "TODO:${todo.id}",
                        targetId = todo.id,
                        message = copy,
                        countsTowardCap = true,
                        deliverAtMillis = allowedAt,
                        nowMillis = now,
                        baseIntervalMs = DAY_MS
                    )
                    return Result.success()
                }
            }
        }

        // 2. Chess & D&D nudges (skip if calendar encouragement already fired today)
        if (!scheduledCalendarToday) {
            val evening = ZonedDateTime.of(today, LocalTime.of(18, 30), zone).toInstant().toEpochMilli()
            val desired = maxOf(now + 60_000L, evening)
            val allowedAt = NudgePolicy.nextAllowedAfterQuiet(desired, settings, zone)

            val chessIdleMs = 4L * DAY_MS
            val dndIdleMs = 5L * DAY_MS

            val lastChess = db.chessDao().getLatestGameTimestamp()
            val chessReady = NudgeType.CHESS !in settings.mutedTypes &&
                lastChess != null && (now - lastChess) >= chessIdleMs

            val campaigns = db.campaignDao().observeAll().first()
            val latestCampaign = campaigns.maxByOrNull { it.updatedAt }
            val dndReady = NudgeType.DND !in settings.mutedTypes &&
                latestCampaign != null && (now - latestCampaign.updatedAt) >= dndIdleMs

            if (chessReady && lastChess != null && (latestCampaign == null || !dndReady || lastChess <= latestCampaign.updatedAt)) {
                enqueueDelivery(
                    uniqueName = "game_chess_$today",
                    type = NudgeType.CHESS,
                    sourceKey = "CHESS",
                    targetId = null,
                    message = NudgeCopy.chess(),
                    countsTowardCap = true,
                    deliverAtMillis = allowedAt,
                    nowMillis = now,
                    baseIntervalMs = WEEK_MS
                )
            } else if (dndReady) {
                enqueueDelivery(
                    uniqueName = "game_dnd_$today",
                    type = NudgeType.DND,
                    sourceKey = "DND:${latestCampaign.id}",
                    targetId = latestCampaign.id,
                    message = NudgeCopy.dnd(latestCampaign.name),
                    countsTowardCap = true,
                    deliverAtMillis = allowedAt,
                    nowMillis = now,
                    baseIntervalMs = WEEK_MS
                )
            }
        }

        return Result.success()
    }

    private fun enqueueDelivery(
        uniqueName: String,
        type: NudgeType,
        sourceKey: String,
        targetId: String?,
        message: NudgeMessage,
        countsTowardCap: Boolean,
        deliverAtMillis: Long,
        nowMillis: Long,
        baseIntervalMs: Long = DAY_MS,
        eventEndMs: Long = 0L
    ) {
        val delay = (deliverAtMillis - nowMillis).coerceAtLeast(1_000L)
        val req = OneTimeWorkRequestBuilder<DeliverNudgeWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    DeliverNudgeWorker.KEY_TYPE to type.prefKey,
                    DeliverNudgeWorker.KEY_SOURCE_KEY to sourceKey,
                    DeliverNudgeWorker.KEY_TARGET_ID to targetId,
                    DeliverNudgeWorker.KEY_TITLE to message.title,
                    DeliverNudgeWorker.KEY_BODY to message.body,
                    DeliverNudgeWorker.KEY_COUNTS_TOWARD_CAP to countsTowardCap,
                    DeliverNudgeWorker.KEY_BASE_INTERVAL_MS to baseIntervalMs,
                    DeliverNudgeWorker.KEY_EVENT_END_MS to eventEndMs,
                    DeliverNudgeWorker.KEY_EXPECTED_AT to deliverAtMillis
                )
            )
            .build()
        WorkManager.getInstance(applicationContext)
            .enqueueUniqueWork(uniqueName, ExistingWorkPolicy.KEEP, req)
    }
}
