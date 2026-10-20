package com.dmgallery.campfire

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ModelDownloadService : Service() {
    private val downloadDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val serviceScope = CoroutineScope(SupervisorJob() + downloadDispatcher)

    companion object {
        const val CHANNEL_ID = "model_download_channel"
        const val NOTIF_ID = 1001
        const val EXTRA_URL = "extra_url"
        const val EXTRA_FILENAME = "extra_filename"
        const val EXTRA_TOKEN = "extra_token"

        var isDownloading = false
            private set
        var currentProgress = 0f
            private set
        var currentStatus = ""
            private set
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val urlStr = intent?.getStringExtra(EXTRA_URL) ?: return START_NOT_STICKY
        val fileName = intent.getStringExtra(EXTRA_FILENAME) ?: "model.litertlm"
        val hfToken = intent.getStringExtra(EXTRA_TOKEN)

        if (isDownloading) return START_NOT_STICKY
        isDownloading = true
        currentProgress = 0f
        currentStatus = "Starting background download..."

        val notification = createNotification("Starting download...", 0)
        try {
            startForeground(NOTIF_ID, notification)
        } catch (_: Exception) {}

        serviceScope.launch {
            var inputStream: java.io.InputStream? = null
            var outputStream: java.io.OutputStream? = null
            var connection: HttpURLConnection? = null

            try {
                val targetFile = File(getExternalFilesDir(null), fileName)
                var currentUrl = urlStr
                var redirects = 0
                val maxRedirects = 10

                while (redirects < maxRedirects) {
                    val url = URL(currentUrl)
                    connection = (url.openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15000
                        readTimeout = 30000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile; rv:120.0) CampfireApp/1.0")
                        setRequestProperty("Accept", "*/*")
                        setRequestProperty("Connection", "close")
                        if (!hfToken.isNullOrBlank() && url.host.contains("huggingface.co")) {
                            setRequestProperty("Authorization", "Bearer ${hfToken.trim()}")
                        }
                    }

                    val responseCode = connection.responseCode
                    if (responseCode == HttpURLConnection.HTTP_MOVED_PERM ||
                        responseCode == HttpURLConnection.HTTP_MOVED_TEMP ||
                        responseCode == HttpURLConnection.HTTP_SEE_OTHER ||
                        responseCode == 307 || responseCode == 308
                    ) {
                        val location = connection.getHeaderField("Location")
                        if (location != null) {
                            currentUrl = if (location.startsWith("http://") || location.startsWith("https://")) {
                                location
                            } else {
                                URL(url, location).toString()
                            }
                            redirects++
                            connection.disconnect()
                            continue
                        }
                    }

                    if (responseCode !in 200..299) {
                        val msg = if (responseCode == 401) {
                            "HTTP 401 Unauthorized: Model requires Hugging Face Access Token."
                        } else {
                            "HTTP $responseCode: ${connection.responseMessage}"
                        }
                        throw java.io.IOException(msg)
                    }
                    break
                }

                val activeConnection = connection ?: throw java.io.IOException("Connection failed")
                val totalSize = activeConnection.getHeaderField("Content-Length")?.toLongOrNull() ?: activeConnection.contentLength.toLong()

                inputStream = activeConnection.inputStream
                outputStream = targetFile.outputStream()

                val buffer = ByteArray(65536)
                var bytesRead: Int
                var downloadedBytes = 0L
                var lastUpdate = 0L

                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    outputStream.write(buffer, 0, bytesRead)
                    downloadedBytes += bytesRead

                    val now = System.currentTimeMillis()
                    if (now - lastUpdate > 500 || downloadedBytes == totalSize) {
                        lastUpdate = now
                        if (totalSize > 0) {
                            currentProgress = (downloadedBytes.toDouble() / totalSize.toDouble()).toFloat()
                            val pct = (currentProgress * 100).toInt()
                            val downloadedMb = downloadedBytes / (1024 * 1024)
                            val totalMb = totalSize / (1024 * 1024)
                            currentStatus = "Downloading... $pct% ($downloadedMb / $totalMb MB)"
                        } else {
                            val downloadedMb = downloadedBytes / (1024 * 1024)
                            currentStatus = "Downloading... $downloadedMb MB"
                        }
                        updateNotification(currentStatus, (currentProgress * 100).toInt())
                    }
                }
                outputStream.flush()
                currentStatus = "Download complete!"
                updateNotification(currentStatus, 100)
            } catch (t: Throwable) {
                currentStatus = "Failed: ${t.localizedMessage ?: t.message}"
                updateNotification(currentStatus, 0)
            } finally {
                try { outputStream?.close() } catch (_: Exception) {}
                try { inputStream?.close() } catch (_: Exception) {}
                try { connection?.disconnect() } catch (_: Exception) {}
                isDownloading = false
                try {
                    stopForeground(STOP_FOREGROUND_DETACH)
                } catch (_: Exception) {}
                stopSelf()
            }
        }

        return START_NOT_STICKY
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Model Downloads",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows progress of AI model downloads in the background"
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(channel)
    }

    private fun createNotification(content: String, progress: Int): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Campfire AI Model Download")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)

        if (progress in 0..100) {
            builder.setProgress(100, progress, progress == 0)
        }
        return builder.build()
    }

    private fun updateNotification(content: String, progress: Int) {
        try {
            val notification = createNotification(content, progress)
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIF_ID, notification)
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        serviceScope.cancel()
        downloadDispatcher.close()
        super.onDestroy()
    }
}
