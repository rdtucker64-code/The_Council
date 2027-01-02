package com.dmgallery.campfire

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat

/**
 * Abstraction over a bounded partial wake lock so service lifecycle & release guarantees
 * are directly unit-testable without Android framework mocks.
 */
interface BuildWakeLockHandle {
    val isHeld: Boolean
    fun acquire(timeoutMs: Long)
    fun release()
}

class BuildWakeLockController(
    private val handleProvider: () -> BuildWakeLockHandle?,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS
) {
    companion object {
        const val DEFAULT_TIMEOUT_MS = 20L * 60L * 1000L // 20 minutes per step safety cap
    }

    private var activeHandle: BuildWakeLockHandle? = null

    @Synchronized
    fun acquireOrRenew() {
        val handle = activeHandle ?: handleProvider()?.also { activeHandle = it } ?: return
        try {
            handle.acquire(timeoutMs)
        } catch (_: Throwable) {}
    }

    @Synchronized
    fun release() {
        val handle = activeHandle ?: return
        activeHandle = null
        try {
            if (handle.isHeld) handle.release()
        } catch (_: Throwable) {}
    }

    @Synchronized
    fun isHeld(): Boolean = activeHandle?.isHeld == true
}

class CampaignBuildService : Service() {
    companion object {
        const val CHANNEL_ID = "campaign_build_channel"
        const val NOTIF_ID = 1002
        const val ACTION_UPDATE_TEXT = "com.dmgallery.campfire.ACTION_UPDATE_BUILD_TEXT"
        const val EXTRA_TEXT = "extra_text"

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var onTimeoutCallback: (() -> Unit)? = null

        private var wakeLockController: BuildWakeLockController? = null

        fun updateNotification(context: Context, text: String) {
            try {
                val mgr = context.getSystemService(NotificationManager::class.java) ?: return
                val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                    .setContentTitle("Campfire D&D World Builder")
                    .setContentText(text)
                    .setSmallIcon(android.R.drawable.ic_menu_agenda)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .build()
                mgr.notify(NOTIF_ID, notif)
                wakeLockController?.acquireOrRenew()
            } catch (_: Throwable) {}
        }

        fun releaseWakeLockSafely() {
            wakeLockController?.release()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        if (wakeLockController == null) {
            wakeLockController = BuildWakeLockController(
                handleProvider = {
                    val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return@BuildWakeLockController null
                    val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "campfire:CampaignBuild")
                    wl.setReferenceCounted(false)
                    object : BuildWakeLockHandle {
                        override val isHeld: Boolean get() = wl.isHeld
                        override fun acquire(timeoutMs: Long) { wl.acquire(timeoutMs) }
                        override fun release() { wl.release() }
                    }
                }
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        isRunning = true
        val text = intent?.getStringExtra(EXTRA_TEXT)?.takeIf { it.isNotBlank() }
            ?: "Generating your campaign world & story..."
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Campfire D&D World Builder")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_agenda)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    NOTIF_ID,
                    notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (_: Exception) {}

        wakeLockController?.acquireOrRenew()
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        isRunning = false
        releaseWakeLockSafely()
        try { onTimeoutCallback?.invoke() } catch (_: Throwable) {}
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Exception) {}
        stopSelf(startId)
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
        releaseWakeLockSafely()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Exception) {}
        super.onDestroy()
    }
}
