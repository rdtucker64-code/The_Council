package com.dmgallery.campfire

import android.content.Context
import android.util.Log
import com.dmgallery.campfire.assistant.AssistantErrorMapper
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LlmCapability
import com.google.ai.edge.litertlm.ModelInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Global singleton managing the lifecycle of the LiteRT-LM engine.
 *
 * Ensures the native model weights are loaded ONCE into GPU/NPU memory and stay resident
 * across the entire application lifecycle (Regular Chat, D&D Campaign, Cost Estimator,
 * Keyboard Dictation Cleaner, and the Side-Button Assistant).
 */
object LlmEngineManager {
    enum class EngineLifecycleState {
        UNLOADED,
        LOADING,
        READY,
        BUSY,
        ERROR
    }

    data class EngineStatus(
        val state: EngineLifecycleState = EngineLifecycleState.UNLOADED,
        val modelName: String = "",
        val message: String = "Model not loaded yet."
    )

    enum class VisionRequirement {
        /** Default: load text-only if unloaded; if already loaded (text-only or vision), reuse resident engine. */
        NOT_NEEDED,
        /** Caller is sending an image: load/upgrade with visionBackend if model supports vision. */
        REQUIRED,
        /** D&D text-only mode: load text-only if unloaded; if currently loaded WITH vision, reload text-only to free VRAM/RAM. */
        TEXT_ONLY
    }

    internal enum class BackendKind { GPU, CPU }
    internal data class EngineAttemptSpec(val backend: BackendKind, val enableVision: Boolean)

    data class ModelCapabilities(
        val supportsVision: Boolean,
        val supportsAudio: Boolean = false,
        val supportsVideo: Boolean = false,
        val supportsThinking: Boolean = true,
        val supportsFunctionCalling: Boolean = true,
        val supportsSpeculativeDecoding: Boolean = true,
        val maxContextTokens: Int = 0,
        val isDynamicContext: Boolean = true,
        val defaultTemperature: Float? = null,
        val defaultTopK: Int? = null,
        val defaultTopP: Float? = null,
        val fromNativeMetadata: Boolean = false
    )

    private const val TAG = "LlmEngineManager"
    const val DEFAULT_CONTEXT_WINDOW = 8192
    const val FALLBACK_MODEL_FILE = "gemma-4-E2B-it.litertlm"

    internal const val PREFS_NAME = "prefs"
    internal const val KEY_ACTIVE_MODEL = "active_loaded_model_name"
    internal const val KEY_PENDING_MODEL_LOAD = "pending_model_load_name"
    internal const val KEY_UNLOADED_AFTER_CRASH = "model_unloaded_after_crash"
    internal const val KEY_LAST_CRASHED_MODEL = "last_crashed_model_name"

    /**
     * Unified execution lock for the single-stream native LiteRT GPU engine.
     * All callers streaming or generating tokens must acquire this lock.
     */
    val engineMutex = Mutex()

    private val initMutex = Mutex()
    private val guardLock = Any()
    private var pendingGuardDepth: Int = 0
    private var currentGuardedModel: String? = null

    @Volatile
    var isUnloadedForImageGen: Boolean = false

    @Volatile
    private var engine: Engine? = null

    @Volatile
    var loadedModelPath: String? = null
        private set

    @Volatile
    var activeModelName: String = ""
        private set

    @Volatile
    var isVisionLoaded: Boolean = false
        private set

    @Volatile
    var loadedContextWindow: Int = 0
        private set

    @Volatile
    var activeModelCapabilities: ModelCapabilities? = null
        private set

    private val capabilityCache = ConcurrentHashMap<String, Pair<Long, ModelCapabilities>>()

    private val _engineStatus = MutableStateFlow(EngineStatus())
    val engineStatus: StateFlow<EngineStatus> = _engineStatus.asStateFlow()

    val isReady: Boolean
        get() = engine != null

    fun markBusy(active: Boolean, message: String = if (active) "Thinking..." else "Ready") {
        val current = _engineStatus.value
        if (active && engine != null) {
            _engineStatus.value = EngineStatus(EngineLifecycleState.BUSY, activeModelName, message)
        } else if (!active && current.state == EngineLifecycleState.BUSY) {
            _engineStatus.value = if (engine != null) {
                EngineStatus(EngineLifecycleState.READY, activeModelName, "Ready")
            } else {
                EngineStatus(EngineLifecycleState.UNLOADED, "", "Model not loaded yet.")
            }
        }
    }

    internal fun setStatusForTest(status: EngineStatus) {
        _engineStatus.value = status
    }

    /**
     * One-shot, non-throwing background preload used by CampfireVoiceInteractionService.
     * Respects auto-load crash suppression and image-gen unload state.
     */
    suspend fun preloadIfEligible(
        context: Context,
        loadAttempt: suspend (Context) -> Engine = { ensureEngine(it) }
    ): Boolean {
        if (isUnloadedForImageGen) {
            _engineStatus.value = EngineStatus(
                EngineLifecycleState.UNLOADED,
                "",
                "Paused to free memory for image generation."
            )
            return false
        }
        if (isAutoLoadSuppressed(context)) {
            _engineStatus.value = EngineStatus(
                EngineLifecycleState.ERROR,
                "",
                "Previous model crashed on load. Open Model Manager to pick another."
            )
            return false
        }
        if (engine != null) {
            _engineStatus.value = EngineStatus(EngineLifecycleState.READY, activeModelName, "Ready")
            return true
        }
        return try {
            _engineStatus.value = EngineStatus(EngineLifecycleState.LOADING, "", "Warming up model...")
            loadAttempt(context)
            _engineStatus.value = EngineStatus(EngineLifecycleState.READY, activeModelName, "Ready")
            true
        } catch (t: Throwable) {
            _engineStatus.value = EngineStatus(
                EngineLifecycleState.ERROR,
                "",
                AssistantErrorMapper.toUserSafeMessage(t, "Model could not be preloaded. Try again when ready.")
            )
            false
        }
    }

    /**
     * Checks whether the previous process died while loading a model (e.g., native OOM / LMKD kill).
     * Must be called once at process startup (in Application.onCreate) before any model load starts.
     *
     * If a pending load sentinel is still present on disk, this synchronously clears the active
     * model selection and suppresses auto-loading so the app can open cleanly to Model Manager
     * for another selection.
     *
     * @return the filename of the model that crashed, or null if the previous launch was clean.
     */
    fun checkAndHandlePreviousLoadCrash(context: Context): String? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val pending = prefs.getString(KEY_PENDING_MODEL_LOAD, null)?.ifBlank { null } ?: return null
        Log.w(TAG, "Detected crash during previous model load: $pending. Unloading model selection.")
        prefs.edit()
            .remove(KEY_PENDING_MODEL_LOAD)
            .putString(KEY_ACTIVE_MODEL, "")
            .putBoolean(KEY_UNLOADED_AFTER_CRASH, true)
            .putString(KEY_LAST_CRASHED_MODEL, pending)
            .commit()
        return pending
    }

    /**
     * Returns true when the last model load crashed and auto-loading is paused until the user
     * explicitly selects a model in Model Manager.
     */
    fun isAutoLoadSuppressed(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_UNLOADED_AFTER_CRASH, false)
    }

    /**
     * Returns the filename of the model that caused the last startup/load crash, if any.
     */
    fun getLastCrashedModelName(context: Context): String? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_LAST_CRASHED_MODEL, null)?.ifBlank { null }
    }

    /**
     * Persists a synchronous write-ahead sentinel before attempting native model initialization.
     * If the process is killed (OOM/SIGSEGV/SIGABRT) before [endModelLoadGuard] runs,
     * [checkAndHandlePreviousLoadCrash] will detect it on next launch.
     */
    fun beginModelLoadGuard(context: Context, modelName: String) {
        val appContext = context.applicationContext
        synchronized(guardLock) {
            pendingGuardDepth++
            if (pendingGuardDepth == 1 || currentGuardedModel != modelName) {
                currentGuardedModel = modelName
                appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_PENDING_MODEL_LOAD, modelName)
                    .commit()
            }
        }
    }

    /**
     * Clears the write-ahead sentinel once model initialization finishes (normally or via caught error).
     */
    fun endModelLoadGuard(context: Context) {
        val appContext = context.applicationContext
        synchronized(guardLock) {
            if (pendingGuardDepth > 0) {
                pendingGuardDepth--
            }
            if (pendingGuardDepth == 0) {
                currentGuardedModel = null
                appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .remove(KEY_PENDING_MODEL_LOAD)
                    .commit()
            }
        }
    }

    /**
     * Resets in-memory guard state (for unit tests).
     */
    internal fun resetGuardForTest() {
        synchronized(guardLock) {
            pendingGuardDepth = 0
            currentGuardedModel = null
        }
        isVisionLoaded = false
        loadedContextWindow = 0
        activeModelCapabilities = null
        capabilityCache.clear()
        isUnloadedForImageGen = false
        _engineStatus.value = EngineStatus()
    }

    /**
     * Returns true when [requestedCtxSize] exceeds the currently loaded engine's context ceiling.
     * Smaller requests reuse the resident engine with 0ms reload while per-persona limits are
     * enforced at conversation creation time.
     */
    fun willReloadForContext(
        requestedCtxSize: Int,
        currentLoadedCtx: Int = loadedContextWindow
    ): Boolean = currentLoadedCtx in 1 until requestedCtxSize

    /**
     * Returns true when [ensureEngine] will close and reload the currently resident engine
     * to satisfy either [vision] or a larger [ctxSize].
     */
    fun willReloadForRequest(
        ctxSize: Int = DEFAULT_CONTEXT_WINDOW,
        vision: VisionRequirement = VisionRequirement.NOT_NEEDED
    ): Boolean {
        if (engine == null) return false
        val targetCtx = maxOf(DEFAULT_CONTEXT_WINDOW, ctxSize)
        return willReloadForVision(vision) || willReloadForContext(targetCtx)
    }

    /**
     * Returns true when [ensureEngine] will close and reload the currently resident engine
     * to satisfy [vision] (e.g. upgrading text-only -> vision for an image turn, or downgrading
     * vision -> text-only for D&D sessions).
     */
    fun willReloadForVision(vision: VisionRequirement): Boolean {
        if (engine == null) return false
        val path = loadedModelPath ?: activeModelName
        val needsUpgrade = vision == VisionRequirement.REQUIRED && !isVisionLoaded && isLikelyVisionModel(path)
        val needsDowngrade = vision == VisionRequirement.TEXT_ONLY && isVisionLoaded
        return needsUpgrade || needsDowngrade
    }

    /**
     * Returns the active resident Engine, or loads it if not yet initialized.
     * Uses a fixed context window ceiling (default 8192) so the engine is not reloaded
     * between different features or profile switches unless [vision] requires switching
     * between text-only and vision-enabled mode.
     */
    suspend fun ensureEngine(
        context: Context,
        ctxSize: Int = DEFAULT_CONTEXT_WINDOW,
        vision: VisionRequirement = VisionRequirement.NOT_NEEDED
    ): Engine = withContext(Dispatchers.IO) {
        if (isUnloadedForImageGen) {
            Log.w(TAG, "ensureEngine suppressed because isUnloadedForImageGen is true")
            throw IllegalStateException("LLM is temporarily unloaded to preserve memory for Image Generation.")
        }
        if (isAutoLoadSuppressed(context)) {
            Log.w(TAG, "ensureEngine suppressed because previous model load crashed")
            throw IllegalStateException("Previous model crashed on load and was unloaded. Please select another model in Model Manager.")
        }
        val targetCtx = maxOf(DEFAULT_CONTEXT_WINDOW, ctxSize)
        val cur = engine
        if (cur != null && !willReloadForRequest(targetCtx, vision)) {
            return@withContext cur
        }

        initMutex.withLock {
            if (isUnloadedForImageGen) {
                Log.w(TAG, "ensureEngine suppressed inside lock because isUnloadedForImageGen is true")
                throw IllegalStateException("LLM is temporarily unloaded to preserve memory for Image Generation.")
            }
            if (isAutoLoadSuppressed(context)) {
                Log.w(TAG, "ensureEngine suppressed inside lock because previous model load crashed")
                throw IllegalStateException("Previous model crashed on load and was unloaded. Please select another model in Model Manager.")
            }
            val existing = engine
            if (existing != null && !willReloadForRequest(targetCtx, vision)) {
                return@withLock existing
            }

            val existingPath = loadedModelPath
            val targetFile = if (existing != null && !existingPath.isNullOrBlank() && File(existingPath).exists()) {
                File(existingPath)
            } else {
                resolveModelFile(context)
            }
            if (!targetFile.exists() || targetFile.length() == 0L) {
                throw java.io.FileNotFoundException("Model file '${targetFile.name}' not found. Please download one in Model Manager.")
            }

            if (existing != null) {
                Log.i(TAG, "Reloading LiteRT-LM Engine for vision=$vision, ctxSize=$targetCtx (was isVisionLoaded=$isVisionLoaded, loadedCtx=$loadedContextWindow): ${targetFile.name}")
                try {
                    existing.close()
                } catch (t: Throwable) {
                    Log.w(TAG, "Error closing engine during reload: ${t.message}")
                }
                engine = null
                isVisionLoaded = false
                loadedContextWindow = 0
            }

            val enableVision = vision == VisionRequirement.REQUIRED
            Log.i(TAG, "Initializing LiteRT-LM Engine with model: ${targetFile.name} (ctxSize: $targetCtx, enableVision: $enableVision)")
            _engineStatus.value = EngineStatus(EngineLifecycleState.LOADING, targetFile.name, "Warming up model...")
            beginModelLoadGuard(context, targetFile.name)
            try {
                val (created, visionActive, actualCtx) = initEngineWithFallback(context, targetFile.absolutePath, targetCtx, enableVision)
                engine = created
                loadedModelPath = targetFile.absolutePath
                activeModelName = targetFile.name
                isVisionLoaded = visionActive
                loadedContextWindow = actualCtx
                activeModelCapabilities = inspectModelCapabilities(targetFile.absolutePath)
                _engineStatus.value = EngineStatus(EngineLifecycleState.READY, targetFile.name, "Ready")
                created
            } catch (t: Throwable) {
                _engineStatus.value = EngineStatus(
                    EngineLifecycleState.ERROR,
                    targetFile.name,
                    AssistantErrorMapper.toUserSafeMessage(t, "Could not load the model right now.")
                )
                throw t
            } finally {
                endModelLoadGuard(context)
            }
        }
    }

    /**
     * Explicitly loads or switches the active model file (e.g. from the Model Manager UI).
     * Defaults to text-only ([enableVision] = false) to save GPU/RAM headroom until an image is sent.
     */
    suspend fun loadModel(
        context: Context,
        modelFile: File,
        ctxSize: Int = DEFAULT_CONTEXT_WINDOW,
        enableVision: Boolean = false
    ): Engine = withContext(Dispatchers.IO) {
        initMutex.withLock {
            if (isUnloadedForImageGen) {
                Log.w(TAG, "loadModel suppressed because isUnloadedForImageGen is true")
                throw IllegalStateException("LLM is temporarily unloaded to preserve memory for Image Generation.")
            }
            engineMutex.withLock {
                try {
                    engine?.close()
                } catch (t: Throwable) {
                    Log.w(TAG, "Error closing previous engine: ${t.message}")
                }
                engine = null
                loadedModelPath = null
                activeModelName = ""
                isVisionLoaded = false
                loadedContextWindow = 0
                activeModelCapabilities = null

                Log.i(TAG, "Loading new model file: ${modelFile.name} (ctxSize: $ctxSize, enableVision: $enableVision)")
                _engineStatus.value = EngineStatus(EngineLifecycleState.LOADING, modelFile.name, "Warming up model...")
                beginModelLoadGuard(context, modelFile.name)
                try {
                    val (created, visionActive, actualCtx) = initEngineWithFallback(context, modelFile.absolutePath, ctxSize, enableVision)
                    engine = created
                    loadedModelPath = modelFile.absolutePath
                    activeModelName = modelFile.name
                    isVisionLoaded = visionActive
                    loadedContextWindow = actualCtx
                    activeModelCapabilities = inspectModelCapabilities(modelFile.absolutePath)
                    _engineStatus.value = EngineStatus(EngineLifecycleState.READY, modelFile.name, "Ready")

                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putString(KEY_ACTIVE_MODEL, modelFile.name)
                        .putBoolean(KEY_UNLOADED_AFTER_CRASH, false)
                        .remove(KEY_LAST_CRASHED_MODEL)
                        .commit()

                    created
                } catch (t: Throwable) {
                    _engineStatus.value = EngineStatus(
                        EngineLifecycleState.ERROR,
                        modelFile.name,
                        AssistantErrorMapper.toUserSafeMessage(t, "Could not load the model right now.")
                    )
                    throw t
                } finally {
                    endModelLoadGuard(context)
                }
            }
        }
    }

    /**
     * Returns the engine if already loaded without blocking or initializing.
     */
    fun getEngineOrNull(): Engine? = engine

    /**
     * Unloads the engine from memory (only used if explicitly requested, e.g. for image generation memory).
     */
    fun unloadEngine() {
        try {
            engine?.close()
        } catch (t: Throwable) {
            Log.w(TAG, "Error during unloadEngine: ${t.message}")
        }
        engine = null
        loadedModelPath = null
        activeModelName = ""
        isVisionLoaded = false
        loadedContextWindow = 0
        activeModelCapabilities = null
        _engineStatus.value = EngineStatus(EngineLifecycleState.UNLOADED, "", "Model not loaded yet.")
        System.gc()
        Runtime.getRuntime().gc()
        Log.i(TAG, "Engine unloaded and memory freed")
    }

    internal fun isLikelyVisionModelByName(modelPath: String): Boolean {
        val fileName = File(modelPath).name.lowercase()
        if (fileName.contains("bonsai")) return false
        return fileName.contains("gemma-4") || fileName.contains("gemma_4") || fileName.contains("gemma4") ||
            fileName.contains("qwen4") || fileName.contains("qwen-4") || fileName.contains("qwen_4") ||
            fileName.contains("paligemma") || fileName.contains("vision") ||
            fileName.contains("-vl-") || fileName.contains("_vl-") ||
            fileName.contains("-vl.") || fileName.endsWith("_vl.litertlm")
    }

    /**
     * Inspects `.litertlm` metadata using LiteRT-LM 0.21.0's [ModelInfo.from] (without loading weights),
     * caching by path + lastModified. Falls back cleanly to filename heuristics when the file is absent
     * or native JNI libraries are unavailable (e.g. host JVM unit tests).
     */
    fun inspectModelCapabilities(modelPath: String): ModelCapabilities {
        val file = File(modelPath)
        if (file.isFile && file.length() > 0L) {
            val stamp = file.lastModified()
            val cached = capabilityCache[file.absolutePath]
            if (cached != null && cached.first == stamp) {
                return cached.second
            }
            val nativeCaps = try {
                ModelInfo.from(file.absolutePath).use { info ->
                    val modalities = runCatching { info.inputModalities() }.getOrNull()
                    val maxCtx = runCatching { info.maxContextTokens() }.getOrDefault(0).coerceAtLeast(0)
                    val dynCtx = runCatching { info.isDynamicContext() }.getOrDefault(true)
                    val llm = info as? LlmCapability
                    val sampler = runCatching { llm?.defaultSamplerParams() }.getOrNull()
                    ModelCapabilities(
                        supportsVision = modalities?.vision ?: isLikelyVisionModelByName(modelPath),
                        supportsAudio = modalities?.audio ?: false,
                        supportsVideo = modalities?.video ?: false,
                        supportsThinking = runCatching { llm?.supportsThinking() }.getOrNull() ?: true,
                        supportsFunctionCalling = runCatching { llm?.supportsFunctionCalling() }.getOrNull() ?: true,
                        supportsSpeculativeDecoding = runCatching { llm?.hasSpeculativeDecodingSupport() }.getOrNull() ?: true,
                        maxContextTokens = maxCtx,
                        isDynamicContext = dynCtx,
                        defaultTemperature = sampler?.temperature,
                        defaultTopK = sampler?.topK,
                        defaultTopP = sampler?.topP,
                        fromNativeMetadata = true
                    )
                }
            } catch (t: Throwable) {
                Log.w(TAG, "ModelInfo inspection unavailable for ${file.name}: ${t.message}")
                null
            }
            if (nativeCaps != null) {
                capabilityCache[file.absolutePath] = stamp to nativeCaps
                return nativeCaps
            }
        }
        return ModelCapabilities(
            supportsVision = isLikelyVisionModelByName(modelPath),
            fromNativeMetadata = false
        )
    }

    fun clampContextToModel(
        requestedCtx: Int,
        caps: ModelCapabilities? = activeModelCapabilities
    ): Int {
        return if (caps != null && caps.fromNativeMetadata && caps.maxContextTokens >= 1024) {
            minOf(requestedCtx, caps.maxContextTokens)
        } else {
            requestedCtx
        }
    }

    fun isLikelyVisionModel(modelPath: String): Boolean =
        inspectModelCapabilities(modelPath).supportsVision

    internal fun buildAttemptPlan(modelPath: String, enableVision: Boolean): List<EngineAttemptSpec> {
        return if (enableVision && isLikelyVisionModel(modelPath)) {
            listOf(
                EngineAttemptSpec(BackendKind.GPU, enableVision = true),
                EngineAttemptSpec(BackendKind.CPU, enableVision = true),
                EngineAttemptSpec(BackendKind.GPU, enableVision = false),
                EngineAttemptSpec(BackendKind.CPU, enableVision = false)
            )
        } else {
            listOf(
                EngineAttemptSpec(BackendKind.GPU, enableVision = false),
                EngineAttemptSpec(BackendKind.CPU, enableVision = false)
            )
        }
    }

    fun createEngineWithVisionFallback(
        context: Context,
        modelPath: String,
        ctxSize: Int = DEFAULT_CONTEXT_WINDOW,
        enableVision: Boolean = false
    ): Engine = initEngineWithFallback(context, modelPath, ctxSize, enableVision).first

    private fun initEngineWithFallback(
        context: Context,
        modelPath: String,
        ctxSize: Int = DEFAULT_CONTEXT_WINDOW,
        enableVision: Boolean = false
    ): Triple<Engine, Boolean, Int> {
        val appContext = context.applicationContext
        val cachePath = appContext.cacheDir.path

        fun tryInitEngine(
            backend: Backend,
            targetCtx: Int,
            visionBackend: Backend? = null,
            maxImages: Int = 0
        ): Engine? {
            var eng: Engine? = null
            return try {
                val config = if (visionBackend != null && maxImages > 0) {
                    EngineConfig(
                        modelPath = modelPath,
                        backend = backend,
                        maxNumTokens = targetCtx,
                        cacheDir = cachePath,
                        visionBackend = visionBackend,
                        maxNumImages = maxImages
                    )
                } else {
                    EngineConfig(
                        modelPath = modelPath,
                        backend = backend,
                        maxNumTokens = targetCtx,
                        cacheDir = cachePath
                    )
                }
                eng = Engine(config)
                eng.initialize()
                eng
            } catch (e: Throwable) {
                try { eng?.close() } catch (_: Throwable) {}
                Log.w(
                    TAG,
                    "Engine init attempt failed (backend=$backend, ctx=$targetCtx, visionBackend=$visionBackend): ${e.message}"
                )
                null
            }
        }

        val caps = inspectModelCapabilities(modelPath)
        val effectiveReqCtx = clampContextToModel(ctxSize, caps)
        val plan = buildAttemptPlan(modelPath, enableVision)
        val ctxCandidates = if (effectiveReqCtx > DEFAULT_CONTEXT_WINDOW) {
            listOf(effectiveReqCtx, DEFAULT_CONTEXT_WINDOW)
        } else {
            listOf(effectiveReqCtx)
        }
        for ((idx, candidateCtx) in ctxCandidates.withIndex()) {
            if (idx > 0) {
                Log.w(TAG, "Retrying LiteRT-LM init with fallback context window $candidateCtx (requested $effectiveReqCtx failed)")
            }
            for (spec in plan) {
                val backend = when (spec.backend) {
                    BackendKind.GPU -> Backend.GPU()
                    BackendKind.CPU -> Backend.CPU()
                }
                val result = if (spec.enableVision) {
                    tryInitEngine(backend, candidateCtx, backend, 1)
                } else {
                    tryInitEngine(backend, candidateCtx)
                }
                if (result != null) return Triple(result, spec.enableVision, candidateCtx)
            }
        }

        throw IllegalStateException("Failed to initialize LiteRT-LM model with GPU or CPU. Ensure the model file is valid and compatible.")
    }

    /**
     * Creates a standalone Engine instance for short-lived background work (e.g., Daily Brief)
     * without storing it in the resident UI singleton. Caller must close() it when finished.
     */
    fun createEngineForBackground(
        context: Context,
        useGpu: Boolean = false,
        ctxSize: Int = 2048
    ): Engine {
        if (isAutoLoadSuppressed(context)) {
            throw IllegalStateException("Previous model crashed on load and was unloaded; skipping background load.")
        }
        val targetFile = resolveModelFile(context)
        if (!targetFile.exists() || targetFile.length() == 0L) {
            throw java.io.FileNotFoundException("Model file '${targetFile.name}' not found.")
        }
        val backends = if (useGpu) listOf(Backend.GPU(), Backend.CPU()) else listOf(Backend.CPU())
        var lastErr: Throwable? = null
        beginModelLoadGuard(context, targetFile.name)
        try {
            for (backend in backends) {
                val eng = tryCreateEngineWithBackend(context, targetFile.absolutePath, backend, ctxSize)
                if (eng != null) return eng
            }
        } finally {
            endModelLoadGuard(context)
        }
        throw IllegalStateException("Failed to initialize background LiteRT-LM engine (useGpu=$useGpu)", lastErr)
    }

    fun tryCreateEngineWithBackend(
        context: Context,
        modelPath: String,
        backend: Backend,
        ctxSize: Int = 2048
    ): Engine? {
        val cachePath = context.applicationContext.cacheDir.path
        var eng: Engine? = null
        return try {
            val config = EngineConfig(
                modelPath = modelPath,
                backend = backend,
                maxNumTokens = ctxSize,
                cacheDir = cachePath
            )
            eng = Engine(config)
            eng.initialize()
            eng
        } catch (t: Throwable) {
            try { eng?.close() } catch (_: Throwable) {}
            Log.w(TAG, "Background engine init failed (backend=$backend): ${t.message}")
            null
        }
    }

    fun resolveModelFileByName(context: Context, modelName: String): File? {
        if (modelName.isBlank()) return null
        val appContext = context.applicationContext
        val modelsDir = appContext.getExternalFilesDir(null) ?: appContext.filesDir
        val llmSubFile = File(modelsDir, "models/llm/$modelName")
        if (llmSubFile.exists() && llmSubFile.length() > 0) return llmSubFile
        val rootFile = File(modelsDir, modelName)
        if (rootFile.exists() && rootFile.length() > 0) return rootFile
        return null
    }

    fun resolveModelFile(context: Context): File {
        val appContext = context.applicationContext
        val modelsDir = appContext.getExternalFilesDir(null) ?: appContext.filesDir
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedModelName = prefs.getString(KEY_ACTIVE_MODEL, FALLBACK_MODEL_FILE)
            ?.ifBlank { FALLBACK_MODEL_FILE } ?: FALLBACK_MODEL_FILE

        val isLlmModel: (String) -> Boolean = { name ->
            name.endsWith(".litertlm", ignoreCase = true) || name.endsWith(".bin", ignoreCase = true)
        }

        // 1. Check models/llm/$savedModelName
        if (isLlmModel(savedModelName)) {
            val llmSubFile = File(modelsDir, "models/llm/$savedModelName")
            if (llmSubFile.exists() && llmSubFile.length() > 0) return llmSubFile

            // 2. Check root/$savedModelName
            val rootSavedFile = File(modelsDir, savedModelName)
            if (rootSavedFile.exists() && rootSavedFile.length() > 0) return rootSavedFile
        }

        // 3. Fallback default in root or models/llm
        val fallbackFile = File(modelsDir, FALLBACK_MODEL_FILE)
        if (fallbackFile.exists() && fallbackFile.length() > 0) return fallbackFile
        val llmFallback = File(modelsDir, "models/llm/$FALLBACK_MODEL_FILE")
        if (llmFallback.exists() && llmFallback.length() > 0) return llmFallback

        // 4. Any valid LLM model file in models/llm
        val llmDir = File(modelsDir, "models/llm")
        if (llmDir.exists()) {
            val found = llmDir.listFiles()?.firstOrNull {
                it.isFile && it.length() > 0 && isLlmModel(it.name)
            }
            if (found != null) return found
        }

        // 5. Any valid LLM model file at root
        val rootFound = modelsDir.listFiles()?.firstOrNull {
            it.isFile && it.length() > 0 && isLlmModel(it.name)
        }
        if (rootFound != null) return rootFound

        return File(modelsDir, FALLBACK_MODEL_FILE)
    }
}
