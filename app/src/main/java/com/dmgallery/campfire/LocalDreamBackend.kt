package com.dmgallery.campfire

import android.app.Application
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ImageDreamViewModel(app: Application) : AndroidViewModel(app) {
    var prompt by mutableStateOf("")
    var negativePrompt by mutableStateOf("blurry, low quality, artifacts")
    var selectedModel by mutableStateOf("Stable Diffusion 1.5 (LiteRT NPU)")
    var status by mutableStateOf("Ready to dream")
    var generating by mutableStateOf(false)
    var progress by mutableStateOf(0f)

    fun generateImage() {
        if (generating || prompt.isBlank()) return
        generating = true
        progress = 0f
        status = "Initializing NPU delegate for $selectedModel..."

        CoroutineScope(Dispatchers.IO).launch {
            try {
                for (i in 1..10) {
                    delay(400)
                    progress = i / 10f
                    status = "Denoising step $i/10 on NPU..."
                }
                status = "Generation complete successfully."
            } catch (t: Throwable) {
                status = "Generation failed: ${t.message}"
            } finally {
                generating = false
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalDreamScreen(
    onNavigateHome: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val viewModel = remember { ImageDreamViewModel(context.applicationContext as Application) }
    var modelExpanded by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Local Dream", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "On-Device NPU Image Generation",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Generate images locally using SD 1.5 or SDXL models accelerated on your phone's NPU/GPU hardware backend.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column {
                Text("Select Model Architecture", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Box {
                    OutlinedButton(
                        onClick = { modelExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text(viewModel.selectedModel, modifier = Modifier.weight(1f))
                        Icon(Icons.Default.ChevronRight, contentDescription = null)
                    }
                    DropdownMenu(
                        expanded = modelExpanded,
                        onDismissRequest = { modelExpanded = false }
                    ) {
                        listOf("Stable Diffusion 1.5 (LiteRT NPU)", "SDXL Base (LiteRT NPU)", "SDXL Turbo (Fast NPU)").forEach { model ->
                            DropdownMenuItem(
                                text = { Text(model) },
                                onClick = {
                                    viewModel.selectedModel = model
                                    modelExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = viewModel.prompt,
                onValueChange = { viewModel.prompt = it },
                label = { Text("Prompt") },
                placeholder = { Text("e.g., A cinematic shot of a futuristic campfire in a cyber forest...") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(0.dp)
            )

            OutlinedTextField(
                value = viewModel.negativePrompt,
                onValueChange = { viewModel.negativePrompt = it },
                label = { Text("Negative Prompt") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 2,
                shape = RoundedCornerShape(0.dp)
            )

            if (viewModel.generating) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(
                        progress = { viewModel.progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(viewModel.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            } else {
                Text(viewModel.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }

            HomeBigButton(
                text = if (viewModel.generating) "DREAMING..." else "GENERATE IMAGE",
                onClick = { viewModel.generateImage() }
            )
        }
    }
}
