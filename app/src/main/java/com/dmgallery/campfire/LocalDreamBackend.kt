package com.dmgallery.campfire

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

object LocalDreamEngine {

    init {
        try {
            System.loadLibrary("stablediffusion_jni")
        } catch (e: Throwable) {
            android.util.Log.e("LocalDreamEngine", "Could not load stablediffusion_jni native library", e)
        }
    }

    interface NativeProgressListener {
        fun onProgress(step: Int, totalSteps: Int, time: Float)
    }

    @JvmStatic
    external fun initQnnNative(nativeLibDir: String): Boolean

    @JvmStatic
    external fun releaseNative()

    @JvmStatic
    private external fun generateNative(
        modelPath: String,
        prompt: String,
        negativePrompt: String,
        backend: String,
        steps: Int,
        progressListener: NativeProgressListener?
    ): ByteArray?

    fun ensureQnnInitialized(context: Context): Boolean {
        return try {
            initQnnNative(context.applicationInfo.nativeLibraryDir)
        } catch (t: Throwable) {
            android.util.Log.w("LocalDreamEngine", "QNN native init warning: ${t.message}")
            false
        }
    }

    suspend fun generateWithFile(
        modelFile: File,
        prompt: String,
        negativePrompt: String = "blurry, low quality, artifacts",
        backend: String = "auto",
        steps: Int = 15,
        onProgress: ((step: Int, totalSteps: Int, time: Float) -> Unit)? = null
    ): Bitmap = withContext(Dispatchers.IO) {
        if (!modelFile.exists() || (modelFile.isFile && modelFile.length() == 0L)) {
            throw IllegalStateException("Model file is missing. Please download Absolute Reality in Model Manager.")
        }

        // Validate that model file isn't an HTML redirect / error page from a failed Civitai download
        if (modelFile.isFile && modelFile.length() < 10L * 1024 * 1024) {
            throw IllegalStateException("Model file is invalid or corrupt (${modelFile.length()} bytes). Please re-download Absolute Reality in Model Manager.")
        }

        val listener = if (onProgress != null) {
            object : NativeProgressListener {
                override fun onProgress(step: Int, totalSteps: Int, time: Float) {
                    onProgress(step, totalSteps, time)
                }
            }
        } else null

        val bytes = generateNative(
            modelPath = modelFile.absolutePath,
            prompt = prompt,
            negativePrompt = negativePrompt,
            backend = backend,
            steps = steps,
            progressListener = listener
        )

        if (bytes == null || bytes.isEmpty()) {
            throw IllegalStateException("Generation failed: Native engine returned no output. Verify model format and logcat output.")
        }

        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw IllegalStateException("Generation failed: Could not decode native output into Bitmap.")

        return@withContext bitmap
    }

    suspend fun generate(
        context: Context,
        prompt: String,
        negativePrompt: String = "blurry, low quality, artifacts",
        backend: String = "auto",
        steps: Int = 15,
        onProgress: ((step: Int, totalSteps: Int, time: Float) -> Unit)? = null
    ): Bitmap = withContext(Dispatchers.IO) {
        ensureQnnInitialized(context)

        val baseDir = context.getExternalFilesDir(null) ?: throw IllegalStateException("External storage unavailable.")
        val imageDir = File(baseDir, "models/image")
        val modelFile = if (imageDir.exists()) {
            imageDir.walkTopDown().firstOrNull { file ->
                (file.isFile && file.length() > 10L * 1024 * 1024 && (
                    file.name.endsWith(".safetensors") ||
                    file.name.endsWith(".bin") ||
                    file.name.endsWith(".gguf") ||
                    file.name.endsWith(".ckpt")
                )) || QnnDreamEngine.isNpuModelDirectory(file)
            } ?: File(baseDir, "models/image/absolute_reality/absolute-reality.safetensors")
        } else {
            File(baseDir, "models/image/absolute_reality/absolute-reality.safetensors")
        }

        if (QnnDreamEngine.isNpuModelDirectory(modelFile) && backend != "cpu") {
            QnnDreamEngine.generate(
                context = context,
                modelDir = modelFile,
                prompt = prompt,
                negativePrompt = negativePrompt,
                steps = steps,
                onProgress = onProgress
            )
        } else {
            generateWithFile(modelFile, prompt, negativePrompt, backend, steps, onProgress)
        }
    }
}

class ImageDreamViewModel(app: Application) : AndroidViewModel(app) {
    var onPrepareMemory: (() -> Unit)? = null
    var onReloadLlm: (() -> Unit)? = null
    var prompt by mutableStateOf("")
    var negativePrompt by mutableStateOf("blurry, low quality, artifacts")
    var installedModels by mutableStateOf<List<File>>(emptyList())
        private set
    var selectedModelFile by mutableStateOf<File?>(null)
    var selectedModelName by mutableStateOf("No model installed")
    var selectedBackend by mutableStateOf("auto")
    var selectedSteps by mutableIntStateOf(15)
    var selectedCfg by mutableFloatStateOf(7.0f)
    var selectedScheduler by mutableStateOf("dpm")
    var status by mutableStateOf("Ready to dream")
    var generating by mutableStateOf(false)
    var progress by mutableStateOf(0f)
    var generatedImageFile by mutableStateOf<File?>(null)
    var lastGenerationTimeText by mutableStateOf<String?>(null)

    val isSelectedModelDmd2: Boolean
        get() = selectedModelName.contains("dmd2", ignoreCase = true) ||
                (selectedModelFile?.let { QnnDreamEngine.resolveModelDirectory(it).name.contains("dmd2", ignoreCase = true) } == true)

    init {
        refreshInstalledModels()
    }

    fun refreshInstalledModels() {
        val context = getApplication<Application>()
        val baseDir = context.getExternalFilesDir(null) ?: return
        val imageDir = File(baseDir, "models/image")

        val foundFiles = mutableListOf<File>()
        if (imageDir.exists()) {
            imageDir.walkTopDown().filter { file ->
                if (file.isDirectory) {
                    QnnDreamEngine.isNpuModelDirectory(file)
                } else {
                    file.length() > 0 && (
                        file.name.endsWith(".safetensors") ||
                        file.name.endsWith(".bin") ||
                        file.name.endsWith(".gguf") ||
                        file.name.endsWith(".tflite") ||
                        file.name.endsWith(".litertlm") ||
                        file.name.endsWith(".ckpt")
                    ) && !QnnDreamEngine.isNpuModelDirectory(file.parentFile ?: File(""))
                }
            }.forEach { foundFiles.add(it) }
        }

        installedModels = foundFiles
        if (foundFiles.isNotEmpty()) {
            if (selectedModelFile == null || !foundFiles.contains(selectedModelFile)) {
                selectModel(foundFiles.first())
            }
        } else {
            selectedModelFile = null
            selectedModelName = "No model installed (Download in Model Manager)"
        }
    }

    fun selectModel(file: File) {
        selectedModelFile = file
        selectedModelName = file.name

        val defaults = ModelConfig.resolveDefaults(file)
        selectedSteps = defaults.steps ?: 20
        selectedCfg = defaults.cfg ?: 7.0f
        selectedScheduler = defaults.scheduler ?: "dpm"

        if (negativePrompt.isBlank() ||
            negativePrompt == "blurry, low quality, artifacts" ||
            negativePrompt.startsWith("worst quality") ||
            negativePrompt.startsWith("lowres")
        ) {
            defaults.negativePrompt?.let { negativePrompt = it }
        }
    }

    fun generateImage() {
        val file = selectedModelFile
        val context = getApplication<Application>()

        if (file == null || !file.exists()) {
            status = "Model missing. Please download Absolute Reality in Model Manager."
            return
        }

        val isNpuModel = QnnDreamEngine.isNpuModelDirectory(file)
        if (!isNpuModel && file.isFile && file.length() < 10L * 1024 * 1024) {
            status = "The downloaded model file is corrupted (${file.length()} bytes). Please re-download Absolute Reality in Model Manager."
            return
        }

        if (generating || prompt.isBlank()) return
        generating = true
        progress = 0f
        lastGenerationTimeText = null
        val genStartTime = System.currentTimeMillis()

        viewModelScope.launch(Dispatchers.IO) {
            try {
                LlmEngineManager.unloadEngine()
                com.dmgallery.campfire.keyboard.WhisperEngineManager.unload()
                onPrepareMemory?.invoke()
                LocalDreamEngine.releaseNative()
                System.gc()
                Runtime.getRuntime().gc()
                kotlinx.coroutines.delay(600)
                val qnnReady = LocalDreamEngine.ensureQnnInitialized(context)
                val qnnLibsPresent = QnnDreamEngine.areQnnLibsPresent(context)
                val qnnGpuLibsPresent = QnnDreamEngine.areQnnGpuLibsPresent(context)

                // Locate any installed NPU model directory if the user selected "npu" while a safetensors model was highlighted
                val npuModelDir: File? = when {
                    isNpuModel -> file
                    file.parentFile != null && QnnDreamEngine.isNpuModelDirectory(file.parentFile!!) -> file.parentFile
                    else -> installedModels.firstOrNull { QnnDreamEngine.isNpuModelDirectory(it) }
                }

                val bitmap = if ((selectedBackend == "npu" || selectedBackend == "auto") &&
                    npuModelDir != null && qnnLibsPresent
                ) {
                    val actualBackendLabel = "NPU (Qualcomm Hexagon V79 QNN)"
                    withContext(Dispatchers.Main) {
                        status = "Initializing $actualBackendLabel for ${npuModelDir.name}..."
                    }

                    try {
                        QnnDreamEngine.generate(
                            context = context,
                            modelDir = npuModelDir,
                            prompt = prompt,
                            negativePrompt = negativePrompt,
                            steps = selectedSteps,
                            cfg = selectedCfg,
                            scheduler = selectedScheduler,
                            onProgress = { step, total, timeSec ->
                                val pct = (step.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                val timeStr = String.format(Locale.US, "%.1fs", timeSec)
                                viewModelScope.launch(Dispatchers.Main) {
                                    progress = pct
                                    status = "Denoising step $step/$total on $actualBackendLabel ($timeStr/step)..."
                                }
                            }
                        )
                    } catch (npuErr: Throwable) {
                        // Fall back to GPU (Adreno OpenCL + QNN) if a safetensors model is available
                        val fallbackSafetensors = if (file.isFile) {
                            file
                        } else {
                            installedModels.firstOrNull { it.isFile && it.name.endsWith(".safetensors") }
                        }
                        if (fallbackSafetensors == null) {
                            throw npuErr
                        }
                        val gpuLabel = "GPU (Adreno OpenCL + QNN)"
                        withContext(Dispatchers.Main) {
                            status = "QNN NPU package unavailable (${npuErr.message}). Running on $gpuLabel..."
                        }
                        LocalDreamEngine.generateWithFile(
                            modelFile = fallbackSafetensors,
                            prompt = prompt,
                            negativePrompt = negativePrompt,
                            backend = "gpu",
                            steps = selectedSteps,
                            onProgress = { step, total, timeSec ->
                                val pct = (step.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                val timeStr = String.format(Locale.US, "%.1fs", timeSec)
                                viewModelScope.launch(Dispatchers.Main) {
                                    progress = pct
                                    status = "Denoising step $step/$total on $gpuLabel ($timeStr/step)..."
                                }
                            }
                        )
                    }
                } else {
                    val activeBackendLabel = when (selectedBackend) {
                        "npu" -> "Adreno OpenCL GPU / CPU (ggml fallback - select a QNN NPU model for Hexagon NPU)"
                        "gpu" -> "GPU (Adreno OpenCL Acceleration via ggml)"
                        "auto" -> "Auto (Adreno OpenCL GPU / CPU fallback)"
                        else -> "CPU (ggml Multi-Threaded OpenMP)"
                    }
                    withContext(Dispatchers.Main) {
                        status = "Initializing $activeBackendLabel for ${file.name}..."
                    }
                    LocalDreamEngine.generateWithFile(
                        modelFile = file,
                        prompt = prompt,
                        negativePrompt = negativePrompt,
                        backend = selectedBackend,
                        steps = selectedSteps,
                        onProgress = { step, total, timeSec ->
                            val pct = (step.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                            val timeStr = String.format(Locale.US, "%.1fs", timeSec)
                            viewModelScope.launch(Dispatchers.Main) {
                                progress = pct
                                status = "Denoising step $step/$total on $activeBackendLabel ($timeStr/step)..."
                            }
                        }
                    )
                }

                val imagesDir = File(context.filesDir, "images")
                if (!imagesDir.exists()) imagesDir.mkdirs()

                val targetFile = File(imagesDir, "dream_${java.util.UUID.randomUUID()}.png")
                targetFile.outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                try { bitmap.recycle() } catch (_: Throwable) {}
                QnnDreamEngine.stopNativeProcess()
                LocalDreamEngine.releaseNative()
                System.gc()
                Runtime.getRuntime().gc()

                val elapsedSec = (System.currentTimeMillis() - genStartTime) / 1000.0f
                val durationText = String.format(Locale.US, "%.1fs", elapsedSec)

                withContext(Dispatchers.Main) {
                    generatedImageFile = targetFile
                    lastGenerationTimeText = "Generated in $durationText"
                    status = "Generation complete in $durationText!"
                    progress = 1.0f
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    status = t.message ?: "Generation failed due to an unknown error."
                }
            } finally {
                withContext(Dispatchers.Main) {
                    generating = false
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalDreamScreen(
    onNavigateHome: () -> Unit,
    onNavigateToViewImages: () -> Unit = {},
    onPrepareMemory: (() -> Unit)? = null,
    onReloadLlm: (() -> Unit)? = null
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val viewModel = remember { ImageDreamViewModel(context.applicationContext as Application) }
    viewModel.onPrepareMemory = onPrepareMemory
    viewModel.onReloadLlm = onReloadLlm

    androidx.activity.compose.BackHandler {
        onNavigateHome()
    }

    DisposableEffect(Unit) {
        LlmEngineManager.isUnloadedForImageGen = true
        com.dmgallery.campfire.keyboard.WhisperEngineManager.unloadAsync()
        onPrepareMemory?.invoke()
        onDispose {
            LocalDreamEngine.releaseNative()
            QnnDreamEngine.stopNativeProcess()
            onReloadLlm?.invoke()
            LlmEngineManager.isUnloadedForImageGen = false
        }
    }
    var modelExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshInstalledModels()
        onPrepareMemory?.invoke()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Local Dream", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onNavigateToViewImages) {
                        Icon(Icons.Default.Collections, contentDescription = "View Images")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column {
                Text("Select Installed Image Model", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Box {
                    OutlinedButton(
                        onClick = { modelExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text(viewModel.selectedModelName, modifier = Modifier.weight(1f))
                        Icon(Icons.Default.ChevronRight, contentDescription = null)
                    }
                    DropdownMenu(
                        expanded = modelExpanded,
                        onDismissRequest = { modelExpanded = false }
                    ) {
                        if (viewModel.installedModels.isEmpty()) {
                            DropdownMenuItem(
                                text = { Text("No installed image models found") },
                                onClick = { modelExpanded = false }
                            )
                        } else {
                            viewModel.installedModels.forEach { file ->
                                val label = if (file.isDirectory) {
                                    "${file.name} [QNN NPU Package]"
                                } else {
                                    val sizeMb = String.format(Locale.US, "%.1f MB", file.length() / (1024.0 * 1024.0))
                                    "${file.name} ($sizeMb)"
                                }
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        viewModel.selectModel(file)
                                        modelExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = viewModel.prompt,
                onValueChange = { viewModel.prompt = it },
                label = { Text("Prompt") },
                placeholder = { Text("e.g., An orange cat sitting peacefully on a wooden deck at sunset...") },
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

            if (viewModel.generatedImageFile != null && viewModel.generatedImageFile!!.exists()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                ) {
                    Column {
                        AsyncImage(
                            model = viewModel.generatedImageFile,
                            contentDescription = "Generated Scene",
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 350.dp),
                            contentScale = ContentScale.FillWidth
                        )
                        viewModel.lastGenerationTimeText?.let { timeStr ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "⏱️ $timeStr",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HomeBigButton(
                text = if (viewModel.generating) "DREAMING..." else "GENERATE IMAGE",
                onClick = { viewModel.generateImage() }
            )
        }
    }
}
