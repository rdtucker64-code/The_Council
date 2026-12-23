package com.dmgallery.campfire

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.dmgallery.campfire.nudge.NudgeNotifier

/**
 * Custom Application class for Campfire.
 * Registers notification channels on process start; LLM warm-up is triggered from MainActivity
 * so background WorkManager jobs do not eagerly load the GPU model.
 */
class CampfireApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        LlmEngineManager.checkAndHandlePreviousLoadCrash(this)
        createNotificationChannels()
        NudgeNotifier.createChannels(this)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = getSystemService(NotificationManager::class.java)

            val remindersChannel = NotificationChannel(
                "reminders_channel",
                "Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications for user reminders"
            }

            val assistantChannel = NotificationChannel(
                "assistant_channel",
                "Campfire Assistant",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Status and persistence for Campfire Assistant"
            }

            notificationManager.createNotificationChannel(remindersChannel)
            notificationManager.createNotificationChannel(assistantChannel)
        }
    }
}
