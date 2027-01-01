package com.dmgallery.campfire.kokoro

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Manages runtime download, integrity verification, and deletion of Kokoro-82M files
 * in app-private storage (`filesDir/kokoro/`).
 */
class KokoroModelStore(context: Context) {

    val baseDir: File = File(context.applicationContext.filesDir, "kokoro")
    val modelFile: File get() = File(baseDir, KokoroCatalog.MODEL_FILE_NAME)
    val voicesFile: File get() = File(baseDir, KokoroCatalog.VOICES_FILE_NAME)
    val configFile: File get() = File(baseDir, KokoroCatalog.CONFIG_FILE_NAME)

    sealed class Status {
        data object NotDownloaded : Status()
        data class PartialOrCorrupt(val reason: String, val bytesOnDisk: Long) : Status()
        data class Ready(
            val modelBytes: Long,
            val voicesBytes: Long,
            val configBytes: Long
        ) : Status() {
            val totalBytes: Long get() = modelBytes + voicesBytes + configBytes
        }
    }

    data class DownloadProgress(
        val fileName: String,
        val fileDownloadedBytes: Long,
        val fileTotalBytes: Long,
        val stepIndex: Int,
        val totalSteps: Int
    ) {
        val overallFraction: Float
            get() {
                val fileFrac = if (fileTotalBytes > 0L) {
                    (fileDownloadedBytes.toFloat() / fileTotalBytes.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                return ((stepIndex + fileFrac) / totalSteps.toFloat()).coerceIn(0f, 1f)
            }
    }

    fun inspectStatus(): Status {
        val hasModel = modelFile.exists()
        val hasVoices = voicesFile.exists()
        val hasConfig = configFile.exists()
        val totalOnDisk = listOf(modelFile, voicesFile, configFile)
            .filter { it.exists() }
            .sumOf { it.length() }

        if (!hasModel && !hasVoices && !hasConfig) {
            return Status.NotDownloaded
        }
        if (!hasModel) {
            return Status.PartialOrCorrupt("Missing ${KokoroCatalog.MODEL_FILE_NAME}", totalOnDisk)
        }
        if (modelFile.length() < KokoroCatalog.MODEL_EXPECTED_MIN_BYTES) {
            return Status.PartialOrCorrupt(
                "Model file too small (${formatBytes(modelFile.length())}); download incomplete or corrupt.",
                totalOnDisk
            )
        }
        if (!hasVoices) {
            return Status.PartialOrCorrupt("Missing ${KokoroCatalog.VOICES_FILE_NAME}", totalOnDisk)
        }
        if (voicesFile.length() != KokoroCatalog.VOICES_EXPECTED_BYTES) {
            return Status.PartialOrCorrupt(
                "Voices file size mismatch (${voicesFile.length()} vs ${KokoroCatalog.VOICES_EXPECTED_BYTES} bytes).",
                totalOnDisk
            )
        }
        if (!hasConfig || configFile.length() < KokoroCatalog.CONFIG_EXPECTED_MIN_BYTES) {
            return Status.PartialOrCorrupt("Missing or incomplete ${KokoroCatalog.CONFIG_FILE_NAME}", totalOnDisk)
        }
        return Status.Ready(
            modelBytes = modelFile.length(),
            voicesBytes = voicesFile.length(),
            configBytes = configFile.length()
        )
    }

    /**
     * Downloads config.json, voices-v1.0.bin, and kokoro-v1.0.int8.onnx into app-private storage.
     * Writes to `.part` files first and verifies size (and SHA-256 for voices) before committing.
     */
    suspend fun downloadAll(
        onProgress: (DownloadProgress) -> Unit
    ): Result<Status.Ready> = withContext(Dispatchers.IO) {
        try {
            if (!baseDir.exists()) baseDir.mkdirs()

            // Step 0: config.json (vocab map from hexgrad/Kokoro-82M)
            downloadFile(
                url = KokoroCatalog.CONFIG_URL,
                target = configFile,
                minBytes = KokoroCatalog.CONFIG_EXPECTED_MIN_BYTES,
                expectedExactBytes = null,
                expectedSha256 = null,
                stepIndex = 0,
                totalSteps = 3,
                onProgress = onProgress
            )
            // Validate JSON vocab
            val configText = configFile.readText(Charsets.UTF_8)
            val vocabObj = JSONObject(configText).optJSONObject("vocab")
            if (vocabObj == null || vocabObj.length() == 0) {
                configFile.delete()
                throw IllegalStateException("Downloaded config.json did not contain a valid vocab dictionary.")
            }

            // Step 1: voices-v1.0.bin (exact size + SHA-256 published)
            downloadFile(
                url = KokoroCatalog.VOICES_URL,
                target = voicesFile,
                minBytes = KokoroCatalog.VOICES_EXPECTED_BYTES,
                expectedExactBytes = KokoroCatalog.VOICES_EXPECTED_BYTES,
                expectedSha256 = KokoroCatalog.VOICES_EXPECTED_SHA256,
                stepIndex = 1,
                totalSteps = 3,
                onProgress = onProgress
            )

            // Step 2: kokoro-v1.0.int8.onnx (minimum size + Content-Length check)
            downloadFile(
                url = KokoroCatalog.MODEL_URL,
                target = modelFile,
                minBytes = KokoroCatalog.MODEL_EXPECTED_MIN_BYTES,
                expectedExactBytes = null,
                expectedSha256 = null,
                stepIndex = 2,
                totalSteps = 3,
                onProgress = onProgress
            )

            val ready = inspectStatus() as? Status.Ready
                ?: throw IllegalStateException("Verification failed after download.")
            Result.success(ready)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private suspend fun downloadFile(
        url: String,
        target: File,
        minBytes: Long,
        expectedExactBytes: Long?,
        expectedSha256: String?,
        stepIndex: Int,
        totalSteps: Int,
        onProgress: (DownloadProgress) -> Unit
    ) {
        val partFile = File(target.parentFile, "${target.name}.part")
        if (partFile.exists()) partFile.delete()

        var conn: HttpURLConnection? = null
        try {
            var currentUrl = url
            var redirects = 0
            while (true) {
                coroutineContext.ensureActive()
                val c = URL(currentUrl).openConnection() as HttpURLConnection
                c.instanceFollowRedirects = false
                c.connectTimeout = 20_000
                c.readTimeout = 30_000
                c.setRequestProperty("User-Agent", "CampfireKokoroSpike/1.0")
                c.setRequestProperty("Accept", "*/*")

                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location")
                        ?: throw IllegalStateException("Redirect ($code) missing Location for ${target.name}")
                    currentUrl = if (loc.startsWith("http://", true) || loc.startsWith("https://", true)) {
                        loc
                    } else {
                        URL(URL(currentUrl), loc).toString()
                    }
                    c.disconnect()
                    redirects++
                    if (redirects > 10) {
                        throw IllegalStateException("Too many redirects downloading ${target.name}")
                    }
                    continue
                }
                if (code !in 200..299) {
                    c.disconnect()
                    throw IllegalStateException("HTTP $code downloading ${target.name}")
                }
                conn = c
                break
            }

            val contentLength = conn.contentLengthLong.takeIf { it > 0L } ?: expectedExactBytes ?: -1L
            var downloaded = 0L
            var lastReported = 0L
            val buffer = ByteArray(64 * 1024)

            onProgress(DownloadProgress(target.name, 0L, contentLength, stepIndex, totalSteps))

            conn.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded - lastReported >= 128 * 1024 || downloaded == contentLength) {
                            lastReported = downloaded
                            onProgress(DownloadProgress(target.name, downloaded, contentLength, stepIndex, totalSteps))
                        }
                    }
                    output.flush()
                }
            }

            val actualBytes = partFile.length()
            if (contentLength > 0L && actualBytes != contentLength) {
                throw IllegalStateException(
                    "Incomplete download for ${target.name}: got $actualBytes of $contentLength bytes"
                )
            }
            if (actualBytes < minBytes) {
                throw IllegalStateException(
                    "File ${target.name} too small ($actualBytes bytes, expected >= $minBytes)"
                )
            }
            if (expectedExactBytes != null && actualBytes != expectedExactBytes) {
                throw IllegalStateException(
                    "Size mismatch for ${target.name}: got $actualBytes, expected $expectedExactBytes"
                )
            }
            if (expectedSha256 != null) {
                val actualHash = sha256Hex(partFile)
                if (!actualHash.equals(expectedSha256, ignoreCase = true)) {
                    throw IllegalStateException(
                        "SHA-256 checksum mismatch for ${target.name}: got ${actualHash.take(12)}..."
                    )
                }
            }

            if (target.exists()) target.delete()
            if (!partFile.renameTo(target)) {
                throw IllegalStateException("Failed to finalize ${target.name}")
            }
            onProgress(DownloadProgress(target.name, actualBytes, actualBytes, stepIndex, totalSteps))
        } catch (t: Throwable) {
            if (partFile.exists()) partFile.delete()
            throw t
        } finally {
            conn?.disconnect()
        }
    }

    fun deleteAll() {
        listOf(
            modelFile,
            voicesFile,
            configFile,
            File(baseDir, "${KokoroCatalog.MODEL_FILE_NAME}.part"),
            File(baseDir, "${KokoroCatalog.VOICES_FILE_NAME}.part"),
            File(baseDir, "${KokoroCatalog.CONFIG_FILE_NAME}.part")
        ).forEach { file ->
            if (file.exists()) {
                runCatching { file.delete() }
            }
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        fun formatBytes(bytes: Long): String {
            return when {
                bytes >= 1_000_000L -> "%.1f MB".format(bytes / 1_000_000.0)
                bytes >= 1_000L -> "%.1f KB".format(bytes / 1_000.0)
                else -> "$bytes B"
            }
        }
    }
}
