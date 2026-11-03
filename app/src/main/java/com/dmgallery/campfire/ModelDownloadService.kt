package com.dmgallery.campfire

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ModelDownloadService : Service() {
    private val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    companion object {
        const val CHANNEL_ID = "model_download_channel"
        const val NOTIF_ID = 1001
        const val EXTRA_MODEL_ID = "extra_model_id"
        const val EXTRA_ACTION = "extra_action"
        const val ACTION_START = "action_start"
        const val ACTION_CANCEL = "action_cancel"
        const val ACTION_RESUME = "action_resume"
        const val ACTION_DELETE_PARTIAL = "action_delete_partial"

        private val queue = ConcurrentLinkedQueue<String>()
        @Volatile
        private var currentModelId: String? = null
        @Volatile
        private var isCancelled = false

        fun isInstalled(filesDir: File, entry: ModelCatalogEntry): Boolean {
            if (entry.id.startsWith("custom_")) return true
            return when (entry.kind) {
                ModelKind.LLM -> {
                    val f = File(filesDir, entry.files.first().fileName)
                    (f.exists() && f.length() > 0) || File(filesDir, "models/llm/${entry.files.first().fileName}").exists()
                }
                ModelKind.CHESS, ModelKind.STT, ModelKind.ZIM -> {
                    val targetDir = File(filesDir, entry.relativeSubDir)
                    val f = File(targetDir, entry.files.first().fileName)
                    f.exists() && f.length() > 0
                }
                ModelKind.TTS -> {
                    val targetDir = File(filesDir, entry.relativeSubDir)
                    if (entry.files.size > 2) {
                        val onnxFiles = entry.files.filter { it.fileName.endsWith(".onnx") }
                        onnxFiles.isNotEmpty() && onnxFiles.all {
                            val f = File(targetDir, it.fileName)
                            f.exists() && f.length() > 100_000L
                        }
                    } else {
                        val f = File(targetDir, entry.files.first().fileName)
                        f.exists() && f.length() > 0
                    }
                }
                ModelKind.IMAGE -> {
                    val targetDir = File(filesDir, entry.relativeSubDir)
                    val marker = File(targetDir, "install_marker.json")
                    targetDir.exists() && marker.exists()
                }
            }
        }

        fun deleteModel(filesDir: File, entry: ModelCatalogEntry): Boolean {
            return try {
                val fileName = entry.files.firstOrNull()?.fileName ?: ""
                val targetDir = File(filesDir, entry.relativeSubDir)
                val targetFile = if (entry.relativeSubDir.isNotBlank()) File(targetDir, fileName) else File(filesDir, fileName)
                val rootFile = File(filesDir, fileName)
                val llmFile = File(filesDir, "models/llm/$fileName")

                if (targetFile.exists()) targetFile.delete()
                if (rootFile.exists()) rootFile.delete()
                if (llmFile.exists()) llmFile.delete()
                if (entry.kind == ModelKind.IMAGE && targetDir.exists()) targetDir.deleteRecursively()
                true
            } catch (_: Exception) {
                false
            }
        }

        fun deletePartial(filesDir: File, entry: ModelCatalogEntry): Boolean {
            return try {
                val targetDir = if (entry.kind == ModelKind.LLM) filesDir else File(filesDir, entry.relativeSubDir)
                val finalFile = File(targetDir, entry.files.first().fileName)
                val partFile = File(finalFile.parentFile, finalFile.name + ".part")
                if (partFile.exists()) partFile.delete() else true
            } catch (_: Exception) {
                false
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.getStringExtra(EXTRA_ACTION) ?: ACTION_START
        val modelId = intent?.getStringExtra(EXTRA_MODEL_ID)

        if (action == ACTION_CANCEL) {
            isCancelled = true
            currentModelId?.let { id ->
                val filesDir = getExternalFilesDir(null)
                val entry = ModelCatalog.get(id)
                val partLen = if (filesDir != null && entry != null) {
                    val targetDir = if (entry.kind == ModelKind.LLM) filesDir else File(filesDir, entry.relativeSubDir)
                    File(targetDir, entry.files.first().fileName + ".part").length()
                } else 0L

                DownloadState.update(
                    id,
                    DownloadItemState(
                        status = DownloadStatus.PAUSED,
                        bytesDone = partLen,
                        bytesTotal = entry?.files?.firstOrNull()?.expectedSize ?: 0L,
                        message = "Paused by user"
                    )
                )
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        if (action == ACTION_DELETE_PARTIAL && modelId != null) {
            val filesDir = getExternalFilesDir(null)
            val entry = ModelCatalog.get(modelId)
            if (filesDir != null && entry != null) {
                deletePartial(filesDir, entry)
            }
            DownloadState.update(modelId, DownloadItemState(status = DownloadStatus.NOT_INSTALLED, message = ""))
            return START_NOT_STICKY
        }

        if (modelId != null) {
            if (!queue.contains(modelId)) {
                queue.offer(modelId)
            }
            val currentState = DownloadState.get(modelId)
            if (currentState.status != DownloadStatus.DOWNLOADING && currentState.status != DownloadStatus.EXTRACTING) {
                DownloadState.update(
                    modelId,
                    currentState.copy(status = DownloadStatus.QUEUED, message = "Queued")
                )
            }
            processQueue()
        }

        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        super.onTimeout(startId, fgsType)
        currentModelId?.let { id ->
            val filesDir = getExternalFilesDir(null)
            val entry = ModelCatalog.get(id)
            val partLen = if (filesDir != null && entry != null) {
                val targetDir = if (entry.kind == ModelKind.LLM) filesDir else File(filesDir, entry.relativeSubDir)
                File(targetDir, entry.files.first().fileName + ".part").length()
            } else 0L

            DownloadState.update(
                id,
                DownloadItemState(
                    status = DownloadStatus.PAUSED,
                    bytesDone = partLen,
                    bytesTotal = entry?.files?.firstOrNull()?.expectedSize ?: 0L,
                    message = "Paused (OS timeout limit reached)"
                )
            )
            postFinalNotification(id, "Download Paused", "Download paused due to OS limit. Tap to resume.")
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun processQueue() {
        if (currentModelId != null) return
        val nextId = queue.poll() ?: run {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        currentModelId = nextId
        isCancelled = false

        scope.launch {
            try {
                executeDownload(nextId)
            } catch (t: Throwable) {
                DownloadState.update(
                    nextId,
                    DownloadState.get(nextId).copy(
                        status = DownloadStatus.FAILED,
                        message = t.message ?: "Unknown error downloading model"
                    )
                )
                postFinalNotification(nextId, "Download Failed", t.message ?: "Error downloading model")
            } finally {
                currentModelId = null
                processQueue()
            }
        }
    }

    private fun fetchRemoteFileSize(urlStr: String, hfToken: String?): Long {
        var currentUrl = urlStr
        var redirects = 0

        while (redirects < 10) {
            try {
                val url = URL(currentUrl)
                val c = url.openConnection() as HttpURLConnection
                c.instanceFollowRedirects = false
                c.connectTimeout = 10000
                c.readTimeout = 10000
                c.requestMethod = "HEAD"
                c.setRequestProperty("User-Agent", "CampfireApp/1.0")
                c.setRequestProperty("Accept", "*/*")

                if (!hfToken.isNullOrBlank() && url.host.contains("huggingface.co", ignoreCase = true)) {
                    c.setRequestProperty("Authorization", "Bearer ${hfToken.trim()}")
                }

                val responseCode = c.responseCode
                if (responseCode in 300..399) {
                    val location = c.getHeaderField("Location")
                    if (location != null) {
                        currentUrl = if (location.startsWith("http://", ignoreCase = true) || location.startsWith("https://", ignoreCase = true)) {
                            location
                        } else {
                            URL(url, location).toString()
                        }
                        redirects++
                        c.disconnect()
                        continue
                    }
                }

                if (responseCode in 200..299) {
                    val len = c.getHeaderField("Content-Length")?.toLongOrNull() ?: 0L
                    val rangeTotal = parseTotalFromContentRange(c.getHeaderField("Content-Range"))
                    val total = if (len > 0L) len else (rangeTotal ?: 0L)
                    c.disconnect()
                    if (total > 0L) return total
                }
                c.disconnect()
                break
            } catch (_: Exception) {
                break
            }
        }
        return 0L
    }

    private suspend fun executeDownload(modelId: String) {
        val entry = ModelCatalog.get(modelId) ?: throw IOException("Model not found in catalog: $modelId")
        val filesDir = getExternalFilesDir(null) ?: throw IOException("External files directory not available")
        val hfToken = getSharedPreferences("prefs", MODE_PRIVATE).getString("hf_token", null)

        val targetDir = if (entry.kind == ModelKind.LLM) filesDir else File(filesDir, entry.relativeSubDir)
        if (!targetDir.exists()) targetDir.mkdirs()

        val fileSpec = entry.files.first()
        val finalFile = File(targetDir, fileSpec.fileName)
        val partFile = File(targetDir, fileSpec.fileName + ".part")

        // Free space check using catalog expectedSize as initial estimate
        val catalogEstimate = if (fileSpec.expectedSize > 0) fileSpec.expectedSize else 50_000_000L
        val multiplier = if (entry.unzip) 2.2 else 1.1
        val requiredSpace = (catalogEstimate * multiplier).toLong()
        val usableSpace = filesDir.usableSpace

        if (usableSpace < requiredSpace) {
            val reqGb = String.format(Locale.US, "%.2f", requiredSpace / (1024.0 * 1024.0 * 1024.0))
            val haveGb = String.format(Locale.US, "%.2f", usableSpace / (1024.0 * 1024.0 * 1024.0))
            throw IOException("Need $reqGb GB free, have $haveGb GB")
        }

        // Start foreground with dataSync type
        try {
            val initialNotif = createNotification(entry.displayName, "Connecting...", 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, initialNotif, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, initialNotif)
            }
        } catch (t: Throwable) {
            throw IOException("Could not start foreground service: ${t.message}")
        }

        // Fetch live remote size from server
        val remoteTotal = fetchRemoteFileSize(fileSpec.url, hfToken)
        val knownBytesTotal = if (remoteTotal > 0L) remoteTotal else (if (fileSpec.expectedSize > 0L) fileSpec.expectedSize else 0L)

        var attempt = 0
        val maxRetries = 5
        val backoffSeconds = intArrayOf(2, 4, 8, 16, 32)

        while (attempt <= maxRetries) {
            if (isCancelled) {
                DownloadState.update(
                    modelId,
                    DownloadItemState(
                        status = DownloadStatus.PAUSED,
                        bytesDone = partFile.length(),
                        bytesTotal = knownBytesTotal,
                        message = "Paused"
                    )
                )
                return
            }

            try {
                val serverTotalBytes = downloadFileWithResume(fileSpec.url, partFile, finalFile, hfToken, modelId, entry.displayName)

                // Size verification against server's actual reported size
                if (serverTotalBytes > 0L && finalFile.length() != serverTotalBytes) {
                    throw IOException("File size mismatch: got ${finalFile.length()} bytes, server reported $serverTotalBytes bytes")
                } else if (finalFile.length() <= 0L) {
                    throw IOException("Downloaded file is empty")
                }

                if (entry.files.size > 1) {
                    for (i in 1 until entry.files.size) {
                        val companionSpec = entry.files[i]
                        val compPart = File(targetDir, companionSpec.fileName + ".part")
                        val compFinal = File(targetDir, companionSpec.fileName)
                        try {
                            val fileNum = i + 1
                            val fileTotal = entry.files.size
                            val progressTitle = if (companionSpec.fileName.endsWith(".onnx")) {
                                "${entry.displayName} [Voice $fileNum/$fileTotal]"
                            } else {
                                "${entry.displayName} [Config $fileNum/$fileTotal]"
                            }
                            downloadFileWithResume(companionSpec.url, compPart, compFinal, hfToken, modelId, progressTitle)
                        } catch (e: Exception) {
                            android.util.Log.w("ModelDownloadService", "Could not download companion file ${companionSpec.fileName}", e)
                        }
                    }
                }

                if (entry.unzip) {
                    DownloadState.update(
                        modelId,
                        DownloadItemState(
                            status = DownloadStatus.EXTRACTING,
                            bytesDone = finalFile.length(),
                            bytesTotal = finalFile.length(),
                            message = "Extracting zip..."
                        )
                    )
                    updateNotification(entry.displayName, "Extracting zip...", -1)
                    extractZipWithZipSlipGuard(finalFile, targetDir)
                    finalFile.delete() // delete zip after extraction
                    File(targetDir, "install_marker.json").writeText(
                        "{\"id\":\"$modelId\",\"timestamp\":${System.currentTimeMillis()},\"files\":[\"${fileSpec.fileName}\"]}"
                    )
                } else if (entry.kind == ModelKind.IMAGE) {
                    File(targetDir, "install_marker.json").writeText(
                        "{\"id\":\"$modelId\",\"timestamp\":${System.currentTimeMillis()},\"files\":[\"${fileSpec.fileName}\"]}"
                    )
                }

                DownloadState.update(
                    modelId,
                    DownloadItemState(
                        status = DownloadStatus.INSTALLED,
                        bytesDone = finalFile.length(),
                        bytesTotal = finalFile.length(),
                        message = "Installed successfully"
                    )
                )
                postFinalNotification(modelId, "Download Complete", "${entry.displayName} is ready.")
                return
            } catch (t: Throwable) {
                if (isCancelled) {
                    DownloadState.update(
                        modelId,
                        DownloadItemState(
                            status = DownloadStatus.PAUSED,
                            bytesDone = partFile.length(),
                            bytesTotal = knownBytesTotal,
                            message = "Paused"
                        )
                    )
                    return
                }
                if (attempt >= maxRetries) {
                    throw t
                }
                attempt++
                val sleepSec = backoffSeconds[(attempt - 1).coerceAtMost(backoffSeconds.size - 1)]
                DownloadState.update(
                    modelId,
                    DownloadItemState(
                        status = DownloadStatus.RETRYING,
                        bytesDone = partFile.length(),
                        bytesTotal = knownBytesTotal,
                        message = "Retrying ($attempt/$maxRetries) in ${sleepSec}s..."
                    )
                )
                updateNotification(entry.displayName, "Retrying ($attempt/$maxRetries)...", -1)
                delay(sleepSec * 1000L)
            }
        }
    }

    private fun downloadFileWithResume(
        urlStr: String,
        partFile: File,
        finalFile: File,
        hfToken: String?,
        modelId: String,
        displayName: String
    ): Long {
        if (finalFile.exists() && finalFile.length() > 1000L) {
            return finalFile.length()
        }
        var currentUrl = urlStr
        var redirects = 0
        var conn: HttpURLConnection? = null

        while (redirects < 10) {
            val url = URL(currentUrl)
            val c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "CampfireApp/1.0")
            c.setRequestProperty("Accept", "*/*")

            // Only send Authorization header to huggingface.co hosts
            if (!hfToken.isNullOrBlank() && url.host.contains("huggingface.co", ignoreCase = true)) {
                c.setRequestProperty("Authorization", "Bearer ${hfToken.trim()}")
            }

            val existingBytes = if (partFile.exists()) partFile.length() else 0L
            if (existingBytes > 0) {
                c.setRequestProperty("Range", "bytes=$existingBytes-")
            }

            val responseCode = c.responseCode
            if (responseCode in 300..399) {
                val location = c.getHeaderField("Location")
                if (location != null) {
                    currentUrl = if (location.startsWith("http://", ignoreCase = true) || location.startsWith("https://", ignoreCase = true)) {
                        location
                    } else {
                        URL(url, location).toString()
                    }
                    redirects++
                    c.disconnect()
                    continue
                }
            }
            conn = c
            break
        }

        val connection = conn ?: throw IOException("Connection failed after redirects")
        val responseCode = connection.responseCode
        val existingBytes = if (partFile.exists()) partFile.length() else 0L

        val contentLengthHeader = connection.getHeaderField("Content-Length")?.toLongOrNull()
        val contentRangeHeader = connection.getHeaderField("Content-Range")
        val serverTotalFromRange = parseTotalFromContentRange(contentRangeHeader)
        val expectedSha256 = connection.getHeaderField("X-Linked-ETag")?.trim()

        val totalBytes = when (responseCode) {
            206 -> {
                existingBytes + (contentLengthHeader ?: 0L)
            }
            200 -> {
                // Server ignored range, restart from 0
                if (partFile.exists()) partFile.delete()
                contentLengthHeader ?: -1L
            }
            416 -> {
                val knownTotal = serverTotalFromRange ?: contentLengthHeader ?: -1L
                if (knownTotal > 0 && existingBytes == knownTotal) {
                    // File already fully downloaded
                    if (finalFile.exists()) finalFile.delete()
                    if (!partFile.renameTo(finalFile)) {
                        throw IOException("Failed to rename completed .part file")
                    }
                    return knownTotal
                } else {
                    if (partFile.exists()) partFile.delete()
                    throw IOException("HTTP 416 Range Not Satisfiable")
                }
            }
            else -> {
                throw IOException("HTTP error $responseCode: ${connection.responseMessage}")
            }
        }

        val append = (responseCode == 206)
        val inputStream: InputStream = connection.inputStream
        val outputStream = FileOutputStream(partFile, append)

        val buffer = ByteArray(65536)
        var bytesRead: Int
        var downloadedBytes = if (append) existingBytes else 0L
        var lastUpdate = 0L

        try {
            while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                if (isCancelled) {
                    throw IOException("Download cancelled by user")
                }
                outputStream.write(buffer, 0, bytesRead)
                downloadedBytes += bytesRead

                val now = System.currentTimeMillis()
                if (now - lastUpdate > 300 || downloadedBytes == totalBytes) {
                    lastUpdate = now
                    val pct = if (totalBytes > 0) ((downloadedBytes.toDouble() / totalBytes.toDouble()) * 100).toInt() else 0
                    val msg = "Downloading... $pct%"
                    DownloadState.update(
                        modelId,
                        DownloadItemState(
                            status = DownloadStatus.DOWNLOADING,
                            bytesDone = downloadedBytes,
                            bytesTotal = totalBytes,
                            message = msg
                        )
                    )
                    updateNotification(displayName, msg, pct)
                }
            }
            outputStream.flush()
        } finally {
            try { inputStream.close() } catch (_: Exception) {}
            try { outputStream.close() } catch (_: Exception) {}
            try { connection.disconnect() } catch (_: Exception) {}
        }

        // Truncated download check: verify bytes received == expected total
        if (totalBytes > 0 && partFile.length() != totalBytes) {
            throw IOException("Truncated download: got ${partFile.length()} bytes, expected $totalBytes bytes")
        }

        // Optional SHA-256 verification if header is present
        if (!expectedSha256.isNullOrBlank() && expectedSha256.length == 64 && expectedSha256.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            val actualSha256 = computeSha256(partFile)
            if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                throw IOException("SHA-256 verification failed: got $actualSha256, expected $expectedSha256")
            }
        }

        if (finalFile.exists()) finalFile.delete()
        if (!partFile.renameTo(finalFile)) {
            throw IOException("Failed to rename .part file to final file name")
        }

        return if (totalBytes > 0L) totalBytes else finalFile.length()
    }

    private fun parseTotalFromContentRange(range: String?): Long? {
        if (range.isNullOrBlank()) return null
        val slash = range.lastIndexOf('/')
        if (slash < 0) return null
        return range.substring(slash + 1).trim().toLongOrNull()
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(65536)
            var bytesRead: Int
            while (input.read(buffer).also { bytesRead = it } != -1) {
                digest.update(buffer, 0, bytesRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun extractZipWithZipSlipGuard(zipFile: File, targetDir: File) {
        val tempDir = File(targetDir.parentFile, "${targetDir.name}_temp")
        if (tempDir.exists()) tempDir.deleteRecursively()
        tempDir.mkdirs()

        try {
            val canonicalTempDirPath = tempDir.canonicalPath
            ZipInputStream(zipFile.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val newFile = File(tempDir, entry.name)
                    val canonicalDestPath = newFile.canonicalPath
                    if (!canonicalDestPath.startsWith(canonicalTempDirPath + File.separator) && canonicalDestPath != canonicalTempDirPath) {
                        throw IOException("Zip slip security vulnerability detected in entry: ${entry.name}")
                    }

                    if (entry.isDirectory) {
                        newFile.mkdirs()
                    } else {
                        newFile.parentFile?.mkdirs()
                        FileOutputStream(newFile).use { fos ->
                            val buffer = ByteArray(65536)
                            var len: Int
                            while (zis.read(buffer).also { len = it } > 0) {
                                fos.write(buffer, 0, len)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            if (targetDir.exists()) targetDir.deleteRecursively()
            if (!tempDir.renameTo(targetDir)) {
                throw IOException("Failed to finalize extracted directory")
            }
        } catch (t: Throwable) {
            if (tempDir.exists()) tempDir.deleteRecursively()
            throw t
        }
    }

    private fun createNotification(title: String, content: String, progress: Int): Notification {
        val cancelIntent = Intent(this, ModelDownloadService::class.java).apply {
            putExtra(EXTRA_ACTION, ACTION_CANCEL)
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            0,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(content)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPendingIntent)

        if (progress in 0..100) {
            builder.setProgress(100, progress, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun updateNotification(title: String, content: String, progress: Int) {
        try {
            val notification = createNotification(title, content, progress)
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIF_ID, notification)
        } catch (_: Exception) {}
    }

    private fun postFinalNotification(modelId: String, title: String, content: String) {
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager?.cancel(NOTIF_ID)

            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(content)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setAutoCancel(true)
                .build()
            manager?.notify(NOTIF_ID + modelId.hashCode(), notification)
        } catch (_: Exception) {}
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

    override fun onDestroy() {
        scope.cancel()
        dispatcher.close()
        super.onDestroy()
    }
}
