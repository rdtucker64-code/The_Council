package com.dmgallery.campfire.estimator.receipts.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dmgallery.campfire.estimator.ProjectEntity
import com.dmgallery.campfire.estimator.receipts.ReceiptViewModel
import com.dmgallery.campfire.estimator.ui.rememberPhotoCapture
import com.dmgallery.campfire.estimator.ui.MediaDirs

/**
 * Step 1 of the receipt flow: get an image and run OCR.
 *
 * Deliberately offers camera first — a real receipt is a physical object in your
 * hand, not a file in a gallery. Gallery import exists for emailed PDFs/screenshots.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptCaptureScreen(
    vm: ReceiptViewModel,
    modelReady: Boolean,
    /**
     * Supplied by the route because constructing a session needs the live Engine.
     * Return null to skip the model pass and use pattern matching only.
     */
    sessionProvider: () -> com.dmgallery.campfire.estimator.LlmSession?,
    onScanned: () -> Unit,
    onOpenReceipts: () -> Unit,
    onBack: () -> Unit
) {
    val scan by vm.scan.collectAsState()
    var lastImage by remember { mutableStateOf<String?>(null) }

    val capture = rememberPhotoCapture(MediaDirs.RECEIPTS) { path ->
        lastImage = path
        // OCR always runs; the model pass only runs if a session is available
        // AND the rules left unresolved lines (see ReceiptViewModel.processPhoto).
        vm.processPhoto(path, session = sessionProvider())
    }

    LaunchedEffect(scan) {
        if (scan is ReceiptViewModel.ScanState.Ready) onScanned()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("SCAN RECEIPT", fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = onOpenReceipts) { Text("SAVED") }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            when (val s = scan) {
                is ReceiptViewModel.ScanState.OcrRunning,
                is ReceiptViewModel.ScanState.ModelRunning -> {
                    Spacer(Modifier.height(60.dp))
                    CircularProgressIndicator()
                    Spacer(Modifier.height(20.dp))
                    Text(
                        when (s) {
                            is ReceiptViewModel.ScanState.OcrRunning -> "Reading the receipt…"
                            is ReceiptViewModel.ScanState.ModelRunning -> s.note
                            else -> ""
                        },
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Everything happens on-device.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                is ReceiptViewModel.ScanState.Failed -> {
                    Spacer(Modifier.height(40.dp))
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(
                            s.message,
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    EstimatorActionButton("TRY AGAIN") { capture.onCaptureWithCamera() }
                    OutlinedButton(onClick = { vm.resetScan() }) { Text("CANCEL") }
                }

                else -> {
                    Text("📸", fontSize = 56.sp)
                    Text(
                        "Photograph the whole receipt",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Dark matte surface, fill the frame, flash off. " +
                            "The photo is saved permanently — the IRS wants the image, not just the numbers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(8.dp))
                    EstimatorActionButton("TAKE PHOTO") { capture.onCaptureWithCamera() }
                    OutlinedButton(
                        onClick = { capture.onPickFromGallery() },
                        modifier = Modifier.fillMaxWidth(0.92f)
                    ) { Text("CHOOSE FROM GALLERY") }

                    HorizontalDivider(Modifier.padding(vertical = 10.dp))

                    Text(
                        if (modelReady)
                            "The on-device model will help read unclear lines."
                        else
                            "No model loaded — receipts will be read by pattern matching only. " +
                                "You can fix anything it misses by hand.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun EstimatorActionButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(0.92f).height(54.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp)
    ) {
        Text(text, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
    }
}
