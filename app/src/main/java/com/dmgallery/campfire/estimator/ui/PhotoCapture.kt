package com.dmgallery.campfire.estimator.ui

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.io.File
import java.util.UUID

/**
 * PHOTO CAPTURE FOR ESTIMATES, RECEIPTS AND PROJECT PHOTOS
 *
 * Campfire has no FileProvider and no camera code today, so this file is the
 * whole of that infrastructure. It follows the two idioms already in the
 * codebase:
 *
 *  - launcher style matches KiwixLibraryScreen / ChessScreen
 *    (`rememberLauncherForActivityResult`), just with image picking
 *    instead of `OpenDocument()`
 *  - the app already writes user media to `filesDir/images/`, so everything
 *    lands under `filesDir` here too. NEVER `cacheDir`: receipts and job photos
 *    are IRS-relevant records and must survive cache eviction.
 */

object MediaDirs {
    const val PROJECT_PHOTOS = "project_photos"
    const val RECEIPTS = "receipts"

    /**
     * Resolves (and creates) a subdirectory of filesDir. Paths stored in the DB
     * are absolute, so a future move to scoped storage only needs this one change.
     */
    fun dir(context: Context, subdir: String): File =
        File(context.filesDir, subdir).apply { if (!exists()) mkdirs() }
}

/**
 * Copies an incoming `content://` Uri into permanent app storage and returns the
 * absolute path. This is required because:
 *   - Content.ImageFile(...) needs a real file path
 *   - a picked Uri's permission is transient and can be revoked
 *   - the receipt image is the artifact the IRS actually wants retained
 *
 * Returns null on failure rather than throwing, so a cancelled pick or a
 * permissions hiccup can't crash a generation run.
 */
fun copyUriToFiles(
    context: Context,
    uri: Uri,
    subdir: String,
    extension: String = "jpg"
): String? = try {
    val dir = MediaDirs.dir(context, subdir)
    val dest = File(dir, "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.$extension")
    context.contentResolver.openInputStream(uri)?.use { input ->
        dest.outputStream().use { output -> input.copyTo(output) }
    }
    if (dest.exists() && dest.length() > 0) dest.absolutePath else null
} catch (t: Throwable) {
    null
}

/** Result bundle returned by [rememberPhotoCapture]. */
class PhotoCaptureState internal constructor(
    val onPickFromGallery: () -> Unit,
    val onCaptureWithCamera: () -> Unit,
    val canUseCamera: Boolean
)

/**
 * Provides gallery-pick and camera-capture launchers that both deliver a
 * permanent file path.
 *
 * Usage:
 *     val capture = rememberPhotoCapture(MediaDirs.PROJECT_PHOTOS) { path ->
 *         photos = photos + path
 *     }
 *     capture.onPickFromGallery()
 *     capture.onCaptureWithCamera()
 */
@Composable
fun rememberPhotoCapture(
    subdir: String,
    onCaptured: (String) -> Unit
): PhotoCaptureState {
    val context = LocalContext.current
    // Holds the FileProvider Uri for the in-flight camera shot. Compose state so
    // it survives recomposition between launch and result.
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCameraPath by remember { mutableStateOf<String?>(null) }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            copyUriToFiles(context, uri, subdir)?.let(onCaptured)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        if (success) {
            pendingCameraPath?.let(onCaptured)
        } else {
            // Shot abandoned — clean up the empty placeholder file.
            pendingCameraPath?.let { p -> runCatching { File(p).delete() } }
        }
        pendingCameraUri = null
        pendingCameraPath = null
    }

    val cameraAvailable = remember(context) {
        runCatching {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        }.getOrDefault(false)
    }

    fun launchCamera() {
        try {
            val dir = MediaDirs.dir(context, subdir)
            val file = File(dir, "cam_${System.currentTimeMillis()}.jpg")
            if (!file.exists()) file.createNewFile()
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            pendingCameraUri = uri
            pendingCameraPath = file.absolutePath
            cameraLauncher.launch(uri)
        } catch (t: Throwable) {
            android.util.Log.e("PhotoCapture", "Camera launch error: ${t.message}", t)
            galleryLauncher.launch("image/*")
        }
    }

    val documentScannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val pageUri = scanResult?.pages?.firstOrNull()?.imageUri
            if (pageUri != null) {
                copyUriToFiles(context, pageUri, subdir)?.let(onCaptured)
            } else {
                launchCamera()
            }
        }
    }

    fun launchDocumentScanner() {
        val activity = context as? Activity
        if (activity == null) {
            launchCamera()
            return
        }
        try {
            val options = GmsDocumentScannerOptions.Builder()
                .setPageLimit(1)
                .setGalleryImportAllowed(true)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build()

            GmsDocumentScanning.getClient(options)
                .getStartScanIntent(activity)
                .addOnSuccessListener { intentSender ->
                    documentScannerLauncher.launch(
                        IntentSenderRequest.Builder(intentSender).build()
                    )
                }
                .addOnFailureListener { t ->
                    android.util.Log.w("PhotoCapture", "Document scanner fallback: ${t.message}", t)
                    launchCamera()
                }
        } catch (t: Throwable) {
            android.util.Log.w("PhotoCapture", "Document scanner init error: ${t.message}", t)
            launchCamera()
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            launchDocumentScanner()
        } else {
            galleryLauncher.launch("image/*")
        }
    }

    return PhotoCaptureState(
        onPickFromGallery = { galleryLauncher.launch("image/*") },
        onCaptureWithCamera = {
            val hasPermission = ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED

            if (hasPermission) {
                launchDocumentScanner()
            } else {
                cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA)
            }
        },
        canUseCamera = cameraAvailable
    )
}
