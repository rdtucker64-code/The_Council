package com.dmgallery.campfire.nudge

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dmgallery.campfire.DatabaseProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NudgeActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_DISMISSED = "com.dmgallery.campfire.nudge.ACTION_DISMISSED"
        const val ACTION_SNOOZE_1D = "com.dmgallery.campfire.nudge.ACTION_SNOOZE_1D"
        const val ACTION_MUTE = "com.dmgallery.campfire.nudge.ACTION_MUTE"
        const val ACTION_TODO_DONE = "com.dmgallery.campfire.nudge.ACTION_TODO_DONE"

        const val EXTRA_SOURCE_KEY = "source_key"
        const val EXTRA_NUDGE_TYPE = "nudge_type"
        const val EXTRA_TARGET_ID = "target_id"
        const val EXTRA_NOTIF_ID = "notif_id"

        private const val ONE_DAY_MS = 24L * 60 * 60 * 1000
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val action = intent.action ?: run {
            pendingResult.finish()
            return
        }
        val sourceKey = intent.getStringExtra(EXTRA_SOURCE_KEY) ?: ""
        val typeKey = intent.getStringExtra(EXTRA_NUDGE_TYPE) ?: ""
        val targetId = intent.getStringExtra(EXTRA_TARGET_ID)
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)

        if (notifId > 0 && action != ACTION_DISMISSED) {
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(notifId)
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = DatabaseProvider.get(appContext)
                val now = System.currentTimeMillis()
                val type = NudgeType.entries.firstOrNull { it.prefKey == typeKey }

                when (action) {
                    ACTION_DISMISSED -> {
                        if (sourceKey.isNotBlank()) {
                            val current = db.nudgeStateDao().get(sourceKey) ?: NudgeStateEntity(key = sourceKey)
                            db.nudgeStateDao().upsert(current.copy(ignoredCount = current.ignoredCount + 1))
                        }
                        db.nudgeLogDao().insert(
                            NudgeLogEntity(
                                type = typeKey,
                                key = sourceKey,
                                at = now,
                                outcome = "ignored",
                                countsTowardCap = false
                            )
                        )
                    }

                    ACTION_SNOOZE_1D -> {
                        val until = now + ONE_DAY_MS
                        if (type == NudgeType.PROJECT && !targetId.isNullOrBlank()) {
                            db.personalProjectDao().setSnoozedUntil(targetId, until)
                        } else if (type == NudgeType.FREE_DAY && !targetId.isNullOrBlank()) {
                            db.todoItemDao().setSnoozedUntil(targetId, until)
                        } else if (type != null) {
                            NudgePrefs.snoozeType(appContext, type, until)
                        }
                        if (sourceKey.isNotBlank()) {
                            val current = db.nudgeStateDao().get(sourceKey) ?: NudgeStateEntity(key = sourceKey)
                            db.nudgeStateDao().upsert(current.copy(snoozedUntil = until))
                        }
                    }

                    ACTION_MUTE -> {
                        if (type == NudgeType.PROJECT && !targetId.isNullOrBlank()) {
                            db.personalProjectDao().setMuted(targetId, true)
                        } else if (type != null) {
                            NudgePrefs.setTypeMuted(appContext, type, true)
                        }
                        if (sourceKey.isNotBlank()) {
                            val current = db.nudgeStateDao().get(sourceKey) ?: NudgeStateEntity(key = sourceKey)
                            db.nudgeStateDao().upsert(current.copy(muted = true))
                        }
                    }

                    ACTION_TODO_DONE -> {
                        if (!targetId.isNullOrBlank()) {
                            db.todoItemDao().setDone(targetId, true)
                        }
                        if (sourceKey.isNotBlank()) {
                            val current = db.nudgeStateDao().get(sourceKey) ?: NudgeStateEntity(key = sourceKey)
                            db.nudgeStateDao().upsert(current.copy(ignoredCount = 0))
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
