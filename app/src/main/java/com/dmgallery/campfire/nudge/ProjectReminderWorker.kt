package com.dmgallery.campfire.nudge

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dmgallery.campfire.DatabaseProvider
import java.time.LocalDate
import java.time.ZoneId

class ProjectReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_PROJECT_ID = "project_id"
        const val KEY_EXPECTED_AT = "expected_at"
    }

    override suspend fun doWork(): Result {
        val projectId = inputData.getString(KEY_PROJECT_ID) ?: return Result.success()
        val expectedAt = inputData.getLong(KEY_EXPECTED_AT, 0L)
        val now = System.currentTimeMillis()
        if (expectedAt > 0L) {
            NudgePrefs.recordWorkerRun(applicationContext, "Project:$projectId", expectedAt, now)
        }

        val db = DatabaseProvider.get(applicationContext)
        val project = db.personalProjectDao().getById(projectId) ?: return Result.success()
        if (project.archived || !project.scheduleEnabled) return Result.success()

        val sourceKey = "PROJECT:${project.id}"
        val settings = NudgePrefs.loadSettings(applicationContext)
        val zone = ZoneId.systemDefault()
        val stateEntity = db.nudgeStateDao().get(sourceKey) ?: NudgeStateEntity(key = sourceKey)
        val sourceState = SourceState(
            ignoredCount = stateEntity.ignoredCount,
            lastSentAt = stateEntity.lastSentAt.takeIf { it > 0L },
            snoozedUntil = maxOf(stateEntity.snoozedUntil, project.snoozedUntil).takeIf { it > 0L },
            muted = stateEntity.muted || project.muted
        )

        val midnightMillis = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        val sentToday = db.nudgeLogDao().countSentCapSince(midnightMillis)
        val baseInterval = if (project.scheduleDow != null) 7L * 24 * 60 * 60 * 1000 else 24L * 60 * 60 * 1000

        val candidate = Candidate(
            type = NudgeType.PROJECT,
            targetId = project.id,
            countsTowardCap = false,
            atMillis = now,
            baseIntervalMs = baseInterval
        )

        when (val verdict = NudgePolicy.evaluate(candidate, settings, sourceState, sentToday, zone)) {
            is Verdict.Allow -> {
                val msg = NudgeCopy.projectReminder(project.name, project.note)
                val posted = NudgeNotifier.post(
                    context = applicationContext,
                    type = NudgeType.PROJECT,
                    sourceKey = sourceKey,
                    targetId = project.id,
                    message = msg,
                    destination = NudgeDestination.Project(project.id)
                )
                if (posted) {
                    db.nudgeStateDao().upsert(stateEntity.copy(lastSentAt = now))
                    db.nudgeLogDao().insert(
                        NudgeLogEntity(
                            type = NudgeType.PROJECT.prefKey,
                            key = sourceKey,
                            at = now,
                            outcome = "sent",
                            countsTowardCap = false
                        )
                    )
                }
            }
            is Verdict.Deny -> {
                db.nudgeLogDao().insert(
                    NudgeLogEntity(
                        type = NudgeType.PROJECT.prefKey,
                        key = sourceKey,
                        at = now,
                        outcome = "suppressed:${verdict.reason}",
                        countsTowardCap = false
                    )
                )
            }
        }

        if (project.repeats && project.scheduleMinute != null) {
            NudgeScheduler.scheduleProject(applicationContext, project)
        } else {
            db.personalProjectDao().upsert(project.copy(scheduleEnabled = false))
        }

        return Result.success()
    }
}
