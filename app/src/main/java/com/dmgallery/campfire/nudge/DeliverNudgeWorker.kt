package com.dmgallery.campfire.nudge

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.dmgallery.campfire.DatabaseProvider
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class DeliverNudgeWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_TYPE = "nudge_type"
        const val KEY_SOURCE_KEY = "source_key"
        const val KEY_TARGET_ID = "target_id"
        const val KEY_TITLE = "title"
        const val KEY_BODY = "body"
        const val KEY_COUNTS_TOWARD_CAP = "counts_toward_cap"
        const val KEY_BASE_INTERVAL_MS = "base_interval_ms"
        const val KEY_IS_RETRY = "is_retry"
        const val KEY_EVENT_END_MS = "event_end_ms"
        const val KEY_EXPECTED_AT = "expected_at"
    }

    override suspend fun doWork(): Result {
        val typeKey = inputData.getString(KEY_TYPE) ?: return Result.success()
        val type = NudgeType.entries.firstOrNull { it.prefKey == typeKey } ?: return Result.success()
        val sourceKey = inputData.getString(KEY_SOURCE_KEY) ?: type.prefKey
        val targetId = inputData.getString(KEY_TARGET_ID)
        val title = inputData.getString(KEY_TITLE) ?: return Result.success()
        val body = inputData.getString(KEY_BODY) ?: return Result.success()
        val countsTowardCap = inputData.getBoolean(KEY_COUNTS_TOWARD_CAP, true)
        val baseIntervalMs = inputData.getLong(KEY_BASE_INTERVAL_MS, 24L * 60 * 60 * 1000)
        val isRetry = inputData.getBoolean(KEY_IS_RETRY, false)
        val eventEndMs = inputData.getLong(KEY_EVENT_END_MS, 0L)
        val expectedAt = inputData.getLong(KEY_EXPECTED_AT, 0L)

        val now = System.currentTimeMillis()
        if (expectedAt > 0L) {
            NudgePrefs.recordWorkerRun(applicationContext, "Deliver:$typeKey", expectedAt, now)
        }

        if (eventEndMs in 1L..now) {
            return Result.success()
        }

        val db = DatabaseProvider.get(applicationContext)
        val zone = ZoneId.systemDefault()
        val settings = NudgePrefs.loadSettings(applicationContext)

        // Re-validate target still exists and is active
        val dest: NudgeDestination = when (type) {
            NudgeType.CHESS -> NudgeDestination.Chess
            NudgeType.DND -> {
                val id = targetId ?: return Result.success()
                if (db.campaignDao().getById(id) == null) return Result.success()
                NudgeDestination.DndCampaign(id)
            }
            NudgeType.CALENDAR -> NudgeDestination.Brief // opens Home cleanly
            NudgeType.PROJECT -> {
                val id = targetId ?: return Result.success()
                val proj = db.personalProjectDao().getById(id) ?: return Result.success()
                if (proj.archived || proj.muted || proj.snoozedUntil > now) return Result.success()
                NudgeDestination.Project(id)
            }
            NudgeType.FREE_DAY -> {
                val id = targetId ?: return Result.success()
                val todo = db.todoItemDao().getById(id) ?: return Result.success()
                if (todo.done || todo.snoozedUntil > now) return Result.success()
                NudgeDestination.Todos
            }
        }

        val stateEntity = db.nudgeStateDao().get(sourceKey) ?: NudgeStateEntity(key = sourceKey)
        val sourceState = SourceState(
            ignoredCount = stateEntity.ignoredCount,
            lastSentAt = stateEntity.lastSentAt.takeIf { it > 0L },
            snoozedUntil = stateEntity.snoozedUntil.takeIf { it > 0L },
            muted = stateEntity.muted
        )

        val midnightMillis = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        val sentToday = db.nudgeLogDao().countSentCapSince(midnightMillis)

        val candidate = Candidate(
            type = type,
            targetId = targetId,
            countsTowardCap = countsTowardCap,
            atMillis = now,
            baseIntervalMs = baseIntervalMs
        )

        when (val verdict = NudgePolicy.evaluate(candidate, settings, sourceState, sentToday, zone)) {
            is Verdict.Deny -> {
                db.nudgeLogDao().insert(
                    NudgeLogEntity(
                        type = type.prefKey,
                        key = sourceKey,
                        at = now,
                        outcome = "suppressed:${verdict.reason}",
                        countsTowardCap = false
                    )
                )
                val retryAt = verdict.retryAt
                if (verdict.reason == "quiet_hours" && !isRetry && retryAt != null && retryAt > now) {
                    if (eventEndMs == 0L || retryAt < eventEndMs) {
                        val delay = (retryAt - now).coerceAtLeast(60_000L)
                        val retryReq = OneTimeWorkRequestBuilder<DeliverNudgeWorker>()
                            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                            .setInputData(
                                workDataOf(
                                    KEY_TYPE to typeKey,
                                    KEY_SOURCE_KEY to sourceKey,
                                    KEY_TARGET_ID to targetId,
                                    KEY_TITLE to title,
                                    KEY_BODY to body,
                                    KEY_COUNTS_TOWARD_CAP to countsTowardCap,
                                    KEY_BASE_INTERVAL_MS to baseIntervalMs,
                                    KEY_IS_RETRY to true,
                                    KEY_EVENT_END_MS to eventEndMs,
                                    KEY_EXPECTED_AT to retryAt
                                )
                            )
                            .build()
                        WorkManager.getInstance(applicationContext)
                            .enqueueUniqueWork("deliver_retry_$sourceKey", ExistingWorkPolicy.REPLACE, retryReq)
                    }
                }
            }

            is Verdict.Allow -> {
                val posted = NudgeNotifier.post(
                    context = applicationContext,
                    type = type,
                    sourceKey = sourceKey,
                    targetId = targetId,
                    message = NudgeMessage(title, body),
                    destination = dest
                )
                if (posted) {
                    db.nudgeStateDao().upsert(stateEntity.copy(lastSentAt = now))
                    db.nudgeLogDao().insert(
                        NudgeLogEntity(
                            type = type.prefKey,
                            key = sourceKey,
                            at = now,
                            outcome = "sent",
                            countsTowardCap = countsTowardCap
                        )
                    )
                    if (type == NudgeType.FREE_DAY && !targetId.isNullOrBlank()) {
                        db.todoItemDao().markSuggested(targetId, now)
                    }
                } else {
                    db.nudgeLogDao().insert(
                        NudgeLogEntity(
                            type = type.prefKey,
                            key = sourceKey,
                            at = now,
                            outcome = "suppressed:no_permission",
                            countsTowardCap = false
                        )
                    )
                }
            }
        }
        return Result.success()
    }
}
