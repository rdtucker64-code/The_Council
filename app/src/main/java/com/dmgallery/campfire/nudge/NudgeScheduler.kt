package com.dmgallery.campfire.nudge

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.dmgallery.campfire.DatabaseProvider
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

object NudgeScheduler {
    private const val DAILY_PLAN_WORK = "campfire_daily_plan"
    private const val BRIEF_WORK = "campfire_daily_brief"
    private const val BRIEF_RUN_NOW_WORK = "campfire_daily_brief_now"
    private const val GPU_PROBE_WORK = "campfire_gpu_probe"

    suspend fun reconcileAll(context: Context) {
        val appContext = context.applicationContext
        val settings = NudgePrefs.loadSettings(appContext)
        if (settings.enabled) {
            scheduleDailyPlan(appContext)
        } else {
            cancelDailyPlan(appContext)
        }

        if (NudgePrefs.isBriefEnabled(appContext)) {
            scheduleBrief(appContext)
        } else {
            cancelBrief(appContext)
        }

        val projects = DatabaseProvider.get(appContext).personalProjectDao().getAllActive()
        for (p in projects) {
            if (settings.enabled && p.scheduleEnabled && !p.muted && p.scheduleMinute != null) {
                scheduleProject(appContext, p)
            } else {
                cancelProject(appContext, p.id)
            }
        }
    }

    fun scheduleDailyPlan(context: Context) {
        val zone = ZoneId.systemDefault()
        val nowZdt = ZonedDateTime.now(zone)
        var nextRun = ZonedDateTime.of(nowZdt.toLocalDate(), LocalTime.of(8, 5), zone)
        if (!nextRun.isAfter(nowZdt)) {
            nextRun = nextRun.plusDays(1)
        }
        val expectedAt = nextRun.toInstant().toEpochMilli()
        val delayMs = (expectedAt - System.currentTimeMillis()).coerceAtLeast(60_000L)

        val req = PeriodicWorkRequestBuilder<DailyPlanWorker>(24, TimeUnit.HOURS, 30, TimeUnit.MINUTES)
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(DailyPlanWorker.KEY_EXPECTED_AT to expectedAt))
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniquePeriodicWork(DAILY_PLAN_WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun cancelDailyPlan(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(DAILY_PLAN_WORK)
    }

    fun runDailyPlanNow(context: Context) {
        val req = OneTimeWorkRequestBuilder<DailyPlanWorker>()
            .setInputData(workDataOf(DailyPlanWorker.KEY_EXPECTED_AT to System.currentTimeMillis()))
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork("${DAILY_PLAN_WORK}_now", ExistingWorkPolicy.REPLACE, req)
    }

    fun scheduleProject(context: Context, project: PersonalProjectEntity) {
        val minute = project.scheduleMinute ?: return
        if (!project.scheduleEnabled || project.archived || project.muted) {
            cancelProject(context, project.id)
            return
        }
        val rule = ScheduleRule(project.scheduleDow, minute, project.repeats)
        val now = Instant.now()
        val next = rule.nextOccurrence(now, ZoneId.systemDefault())
        val expectedAt = next.toEpochMilli()
        val delayMs = (expectedAt - now.toEpochMilli()).coerceAtLeast(15_000L)

        val req = OneTimeWorkRequestBuilder<ProjectReminderWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    ProjectReminderWorker.KEY_PROJECT_ID to project.id,
                    ProjectReminderWorker.KEY_EXPECTED_AT to expectedAt
                )
            )
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork("project_${project.id}", ExistingWorkPolicy.REPLACE, req)
    }

    fun cancelProject(context: Context, projectId: String) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork("project_$projectId")
    }

    fun scheduleBrief(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresCharging(true)
            .build()

        val req = PeriodicWorkRequestBuilder<BriefWorker>(24, TimeUnit.HOURS, 1, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniquePeriodicWork(BRIEF_WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun cancelBrief(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(BRIEF_WORK)
    }

    fun runBriefNow(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = OneTimeWorkRequestBuilder<BriefWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(BRIEF_RUN_NOW_WORK, ExistingWorkPolicy.REPLACE, req)
    }

    fun runGpuProbe(context: Context) {
        val req = OneTimeWorkRequestBuilder<GpuProbeWorker>().build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(GPU_PROBE_WORK, ExistingWorkPolicy.REPLACE, req)
    }
}
