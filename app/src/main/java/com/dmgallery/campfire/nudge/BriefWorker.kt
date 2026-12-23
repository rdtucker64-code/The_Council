package com.dmgallery.campfire.nudge

import android.app.ActivityManager
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dmgallery.campfire.DatabaseProvider
import com.dmgallery.campfire.LlmEngineManager
import java.time.LocalDate
import java.time.ZoneId

class BriefWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!NudgePrefs.isBriefEnabled(applicationContext)) return Result.success()

        val now = System.currentTimeMillis()
        if (LlmEngineManager.isUnloadedForImageGen) {
            NudgePrefs.recordBriefStatus(applicationContext, now, "Skipped (image gen active)")
            return Result.success()
        }

        val am = applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        if (memInfo.lowMemory) {
            NudgePrefs.recordBriefStatus(applicationContext, now, "Skipped (low memory)")
            return Result.success()
        }

        val db = DatabaseProvider.get(applicationContext)
        val feeds = db.briefFeedDao().getEnabled().take(3)
        if (feeds.isEmpty()) {
            NudgePrefs.recordBriefStatus(applicationContext, now, "No enabled feeds")
            return Result.success()
        }

        val fetchedPairs = mutableListOf<Pair<String, FeedItem>>()
        var anyFetchSucceeded = false
        for (feed in feeds) {
            val res = RssFetcher.fetch(feed, maxItems = 5)
            res.onSuccess { fetched ->
                anyFetchSucceeded = true
                fetched.items.forEach { item ->
                    fetchedPairs.add(fetched.feedTitle to item)
                }
            }
        }

        if (!anyFetchSucceeded) {
            NudgePrefs.recordBriefStatus(applicationContext, now, "Network error (retrying)")
            return if (runAttemptCount < 2) Result.retry() else Result.failure()
        }

        val deduped = fetchedPairs
            .distinctBy { (_, item) -> item.link.ifBlank { item.title } }
            .take(4)

        if (deduped.isEmpty()) {
            NudgePrefs.recordBriefStatus(applicationContext, now, "Feeds had no items")
            return Result.success()
        }

        val useGpu = NudgePrefs.getBriefBackend(applicationContext) == NudgePrefs.BACKEND_GPU
        val (bullets, backendUsed) = BriefSummarizer.summarizeWithLocalGemma(
            context = applicationContext,
            items = deduped,
            useGpu = useGpu
        )

        val today = LocalDate.now(ZoneId.systemDefault()).toString()
        db.briefDao().upsert(
            BriefEntity(
                day = today,
                itemsJson = BriefSummarizer.encodeBulletsJson(bullets),
                createdAt = System.currentTimeMillis(),
                backend = backendUsed
            )
        )
        db.briefDao().pruneBefore(LocalDate.now(ZoneId.systemDefault()).minusDays(14).toString())
        NudgePrefs.recordBriefStatus(
            applicationContext,
            System.currentTimeMillis(),
            "OK (${bullets.size} items, $backendUsed)"
        )
        return Result.success()
    }
}
