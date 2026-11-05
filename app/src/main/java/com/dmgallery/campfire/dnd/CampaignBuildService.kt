package com.dmgallery.campfire

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat

class CampaignBuildService : Service() {
    companion object {
        const val CHANNEL_ID = "campaign_build_channel"
        const val NOTIF_ID = 1002
        var isRunning = false
            private set
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        isRunning = true
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Campfire D&D World Builder")
            .setContentText("Gemma is generating your campaign world & story in the background...")
            .setSmallIcon(android.R.drawable.ic_menu_agenda)
            .setOngoing(true)
            .build()

        try {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    NOTIF_ID,
                    notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (_: Exception) {}

        return START_NOT_STICKY
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Campaign Building",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows status of background D&D campaign generation"
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        isRunning = false
        try {
            stopForeground(STOP_FOREGROUND_DETACH)
        } catch (_: Exception) {}
        super.onDestroy()
    }
}
