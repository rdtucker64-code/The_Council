package com.dmgallery.campfire.estimator

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dmgallery.campfire.DatabaseProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class EstimatorViewModel(app: Application) : AndroidViewModel(app) {

    private val db = DatabaseProvider.get(app)

    private val projectDao = db.projectDao()
    private val estimateDao = db.estimateDao()
    private val lineDao = db.estimateLineDao()
    private val feeDao = db.estimateFeeDao()
    private val scopeDao = db.scopeItemDao()
    private val photoDao = db.projectPhotoDao()
    private val receiptDao = db.receiptDao()
    private val receiptItemDao = db.receiptItemDao()
    private val takeoffDao = db.takeoffInputDao()
    private val runDao = db.generationRunDao()
    private val costBookDao = db.costBookDao()
    private val priceObsDao = db.priceObservationDao()

    private val prefs = app.getSharedPreferences("estimator_state_prefs", Context.MODE_PRIVATE)
    private val runsDir = File(app.filesDir, "estimator_runs")

    companion object {
        private var persistentSelectedProjectId: String? = null
        private var persistentPendingReview: GenerationResult? = null
        private var persistentPendingJob: PendingJob? = null
        private var persistentQuestions: QuestionSet? = null
        private var persistentPendingScope: ScopeWorkflow? = null
        private var persistentBuildState: EstimatorBuildState? = null
    }

    // ─── Observable state ────────────────────────────────────────────────────

    private val _projects = MutableStateFlow<List<ProjectEntity>>(emptyList())
    val projects: StateFlow<List<ProjectEntity>> = _projects.asStateFlow()

    private val _generating = MutableStateFlow(false)
    val generating: StateFlow<Boolean> = _generating.asStateFlow()

    private val _progress = MutableStateFlow(GenerationProgress("Idle"))
    val progress: StateFlow<GenerationProgress> = _progress.asStateFlow()

    /** Set when a generation run finishes and the review screen should open. */
    private val _pendingReview = MutableStateFlow<GenerationResult?>(null)
    val pendingReview: StateFlow<GenerationResult?> = _pendingReview.asStateFlow()

    /** Question set awaiting answers, between the brief and generation. */
    private val _questions = MutableStateFlow<QuestionSet?>(null)
    val questions: StateFlow<QuestionSet?> = _questions.asStateFlow()

    private val _questionsLoading = MutableStateFlow(false)
    val questionsLoading: StateFlow<Boolean> = _questionsLoading.asStateFlow()

    /** Carries the brief/photos forward while the user answers questions. */
    data class PendingJob(
        val name: String,
        val brief: String,
        val takeoff: Map<String, Double>,
        val photoPaths: List<String>,
        val enableVision: Boolean,
        val spec: JobSpec = JobSpec()
    )
    private var pendingJob: PendingJob? = null

    private val _pendingSpec = MutableStateFlow<JobSpec?>(null)
    val pendingSpec: StateFlow<JobSpec?> = _pendingSpec.asStateFlow()

    private val _pendingScopeWorkflow = MutableStateFlow<ScopeWorkflow?>(null)
    val pendingScopeWorkflow: StateFlow<ScopeWorkflow?> = _pendingScopeWorkflow.asStateFlow()

    private val _specError = MutableStateFlow<String?>(null)
    val specError: StateFlow<String?> = _specError.asStateFlow()

    private val _selectedProjectId = MutableStateFlow<String?>(null)
    val selectedProjectId: StateFlow<String?> = _selectedProjectId.asStateFlow()

    private var pendingAnswerEffects: AnswerEffects = AnswerEffects()

    init {
        val savedProjectId = persistentSelectedProjectId ?: prefs.getString("selected_project_id", null)
        if (savedProjectId != null) {
            _selectedProjectId.value = savedProjectId
            persistentSelectedProjectId = savedProjectId
        }

        if (persistentPendingReview != null) {
            _pendingReview.value = persistentPendingReview
        } else {
            val pendingProjId = prefs.getString("pending_review_project_id", null)
            val pendingEstId = prefs.getString("pending_review_estimate_id", null)
            if (pendingProjId != null && pendingEstId != null) {
                viewModelScope.launch {
                    try {
                        val lines = lineDao.getForEstimate(pendingEstId)
                        val fees = feeDao.getForEstimate(pendingEstId)
                        val scope = scopeDao.getForProject(pendingProjId)
                        if (lines.isNotEmpty()) {
                            val restoredResult = GenerationResult(
                                projectId = pendingProjId,
                                estimateId = pendingEstId,
                                lines = lines,
                                fees = fees,
                                scopeItems = scope,
                                gaps = emptyList(),
                                warnings = emptyList()
                            )
                            _pendingReview.value = restoredResult
                            persistentPendingReview = restoredResult
                        }
                    } catch (_: Exception) {}
                }
            }
        }

        if (persistentQuestions != null) {
            _questions.value = persistentQuestions
            pendingJob = persistentPendingJob
        }

        if (persistentPendingScope != null) {
            _pendingScopeWorkflow.value = persistentPendingScope
        } else {
            // Restore the most recent in-progress ESTIMATING draft per-project from Room after process restart
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val allProjects = projectDao.getProjectsSync()
                    val estimating = allProjects
                        .filter { it.status == ProjectStatus.ESTIMATING && !it.specJson.isNullOrBlank() }
                        .maxByOrNull { it.updatedAt }
                    if (estimating != null) {
                        val json = org.json.JSONObject(estimating.specJson!!)
                        if (json.has("workflowJson")) {
                            val restoredBuild = EstimatorBuildState.fromJson(json)
                            val savedTakeoff = takeoffDao.getForProject(estimating.id).associate { it.key to it.value }
                            val restoredEffects = restoredBuild.toAnswerEffects(savedTakeoff)
                            val wfJson = restoredBuild.workflowJson
                            if (!wfJson.isNullOrBlank()) {
                                val restoredWf = ScopeWorkflow.fromJson(org.json.JSONObject(wfJson))
                                persistentBuildState = restoredBuild
                                pendingAnswerEffects = restoredEffects
                                persistentPendingScope = restoredWf
                                _pendingScopeWorkflow.value = restoredWf
                            }
                        }
                    }
                } catch (_: Exception) {}
            }
        }

        viewModelScope.launch {
            projectDao.observeAll()
                .catch { emit(emptyList()) }
                .collect { _projects.value = it }
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val seedVersion = prefs.getInt("costbook_seed_version", 0)
                if (seedVersion < 2) {
                    CostBookDefaults.resetToDefaults(costBookDao, db.priceObservationDao())
                    prefs.edit().putInt("costbook_seed_version", 2).apply()
                } else {
                    CostBookDefaults.seedIfEmpty(costBookDao)
                }
            } catch (_: Exception) {}
        }
    }

    /**
     * Resets material prices in CostBook to clean verified defaults,
     * clearing out corrupted entries from receipt tracker testing.
     */
    fun resetCostBookToDefaults() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                CostBookDefaults.resetToDefaults(costBookDao, db.priceObservationDao())
                prefs.edit().putInt("costbook_seed_version", 2).apply()
            } catch (e: Exception) {
                Log.w("EstimatorVM", "Failed to reset cost book: ${e.message}")
            }
        }
    }

    // ─── Generation ──────────────────────────────────────────────────────────

    /**
     * [session] is supplied by the caller (MainActivity) because constructing it
     * requires the live Engine. This keeps the engine lifecycle owned in one
     * place, exactly as the rest of Campfire already does.
     */
    // ─── Scope-First Workflow ──────────────────────────────────────────────────

    /**
     * Progressive entry point: checks for knowledge gaps (timeline, sqft measurements, inclusions).
     * If gaps exist, pauses generation and presents the clarifying wizard.
     * If all facts are known, directly generates the Scope of Work.
     */
    fun clearScopeError() {
        _specError.value = null
    }

    fun initiateScopeGeneration(
        session: LlmSession?,
        name: String,
        brief: String,
        takeoff: Map<String, Double> = emptyMap(),
        photoPaths: List<String> = emptyList(),
        useVision: Boolean = false
    ) {
        if (session == null) {
            _specError.value = "No AI model is loaded. Open Model Manager and load a model before generating a scope."
            return
        }
        _specError.value = null
        val projId = UUID.randomUUID().toString()
        val explicitTrades = ScopeGenerator.findExplicitTrades(brief)
        val explicitDuration = takeoff[TakeoffKeys.DURATION_DAYS]?.takeIf { it > 0.0 }
            ?: ScopeGenerator.findExplicitDuration(brief)
        val initialTakeoff = if (explicitDuration != null) {
            takeoff + (TakeoffKeys.DURATION_DAYS to explicitDuration)
        } else {
            takeoff
        }

        _questionsLoading.value = true
        _progress.value = GenerationProgress("Analyzing trades & drafting project scope...")
        viewModelScope.launch {
            try {
                val resolvedName = if (name.isNotBlank()) name else ScopeGenerator.generateProjectName(session, brief)
                val detIntake = BriefIntakeEngine.extractDeterministic(brief, initialTakeoff)
                val enrichedTakeoff = initialTakeoff.toMutableMap().apply {
                    detIntake.toTakeoffMap().forEach { (k, v) -> if (k !in this) put(k, v) }
                }
                val initialBuildState = EstimatorBuildState(
                    projectId = projId,
                    projectName = resolvedName,
                    originalBrief = brief,
                    explicitTrades = explicitTrades,
                    durationDays = explicitDuration ?: 0.0,
                    measurements = enrichedTakeoff,
                    structuredFacts = detIntake.facts,
                    exclusions = detIntake.exclusions,
                    roundNumber = 1
                )
                persistentBuildState = initialBuildState
                pendingAnswerEffects = AnswerEffects(takeoff = enrichedTakeoff)
                pendingJob = PendingJob(resolvedName, brief, enrichedTakeoff, photoPaths, useVision)

                // Save initial project entity immediately to DB (DnD CampaignBuilder pattern)
                val now = System.currentTimeMillis()
                projectDao.upsert(
                    ProjectEntity(
                        id = projId,
                        name = resolvedName,
                        brief = brief,
                        status = ProjectStatus.ESTIMATING,
                        priceRegion = "Portland, ME",
                        specJson = initialBuildState.toJson().toString(),
                        createdAt = now,
                        updatedAt = now
                    )
                )

                // 1. Draft the scope of work using the loaded LLM (with vision if photos attached) + deterministic clarifier
                val draftWorkflow = ScopeGenerator.generate(
                    projectId = projId,
                    projectName = resolvedName,
                    brief = brief,
                    takeoff = initialTakeoff,
                    photoPaths = photoPaths,
                    session = session,
                    answerEffects = pendingAnswerEffects,
                    allowDeterministicFallback = false,
                    useVision = useVision
                )
                _pendingScopeWorkflow.value = draftWorkflow
                persistentPendingScope = draftWorkflow
                persistBuildStateAndTakeoff(initialBuildState, draftWorkflow)

                // 2. Questions come directly from what the model couldn't resolve on this job (draft gaps)
                val draftGaps = draftWorkflow.gaps

                if (draftGaps.isNotEmpty()) {
                    val questionSet = QuestionSet(
                        questions = draftGaps,
                        intro = "A few details needed to complete this scope."
                    )
                    _questions.value = questionSet
                    persistentQuestions = questionSet
                    persistentPendingJob = pendingJob
                } else {
                    _questions.value = null
                    persistentQuestions = null
                }
            } catch (t: Throwable) {
                Log.w("EstimatorVM", "LLM scope generation failed: ${t.message}")
                _questions.value = null
                persistentQuestions = null
                _pendingScopeWorkflow.value = null
                persistentPendingScope = null
                _specError.value = EstimatorErrorMapper.toUserSafeMessage(
                    t,
                    fallback = "Could not generate the scope of work right now. Please try again."
                )
            } finally {
                _questionsLoading.value = false
            }
        }
    }

    /**
     * Resumes scope generation after clarifying questions are answered in the wizard.
     * Incorporates answers into cumulative project notes and checks for recursive follow-ups.
     */
    fun generateScopeWithAnswers(session: LlmSession?, answers: Map<String, Answer>) {
        val job = pendingJob ?: return
        val set = _questions.value
        val effects = if (set != null) QuestionEngine.apply(set.questions, answers, job.spec) else AnswerEffects()

        // Merge with existing answer effects
        val mergedEffects = AnswerEffects(
            takeoff = pendingAnswerEffects.takeoff + effects.takeoff,
            forcePhases = pendingAnswerEffects.forcePhases + effects.forcePhases,
            excludePhases = pendingAnswerEffects.excludePhases + effects.excludePhases,
            notes = pendingAnswerEffects.notes + effects.notes,
            flags = pendingAnswerEffects.flags + effects.flags,
            raw = pendingAnswerEffects.raw + effects.raw,
            spec = effects.spec ?: pendingAnswerEffects.spec
        )
        pendingAnswerEffects = mergedEffects

        // Update persistent build state and project notes (DnD CampaignBuilder pattern)
        val currentBuild = persistentBuildState ?: EstimatorBuildState(
            projectId = _pendingScopeWorkflow.value?.projectId ?: UUID.randomUUID().toString(),
            projectName = job.name,
            originalBrief = job.brief,
            explicitTrades = ScopeGenerator.findExplicitTrades(job.brief)
        )
        val updatedBuild = currentBuild.withAnswerEffects(effects, set?.questions ?: emptyList(), answers)
        persistentBuildState = updatedBuild

        _questions.value = null
        persistentQuestions = null

        val draft = _pendingScopeWorkflow.value
        val updatedScope = if (draft != null) {
            ScopeGenerator.updateWithAnswers(draft, mergedEffects)
        } else {
            null
        }

        // Persist structured build state, workflow, and takeoff rows to Room immediately
        viewModelScope.launch(Dispatchers.IO) {
            persistBuildStateAndTakeoff(updatedBuild, updatedScope ?: draft)
        }

        // Check if there are remaining gaps to clarify (recursive loop 1, capped at 2 rounds)
        val remainingGaps = updatedScope?.gaps?.filterNot { gap ->
            gap.id in mergedEffects.raw.keys || (gap.targetKey != null && gap.targetKey in mergedEffects.takeoff.keys)
        } ?: emptyList()

        if (remainingGaps.isNotEmpty() && updatedBuild.roundNumber <= 2) {
            // Round 2 follow-up questions
            val followUpSet = QuestionSet(
                questions = remainingGaps,
                intro = "A few follow-up details to finalize scope."
            )
            _questions.value = followUpSet
            persistentQuestions = followUpSet
            _pendingScopeWorkflow.value = updatedScope
            persistentPendingScope = updatedScope
        } else {
            // Scope is complete! Proceed to ScopeApprovalScreen
            if (updatedScope != null) {
                _pendingScopeWorkflow.value = updatedScope
                persistentPendingScope = updatedScope
            } else {
                val mergedTakeoff = job.takeoff.toMutableMap().apply {
                    putAll(mergedEffects.takeoff)
                }
                generateScopeOfWork(
                    session = session,
                    name = job.name,
                    brief = job.brief,
                    takeoff = mergedTakeoff,
                    photoPaths = job.photoPaths,
                    useVision = job.enableVision,
                    answerEffects = mergedEffects
                )
            }
        }
    }

    fun generateScopeOfWork(
        session: LlmSession?,
        name: String,
        brief: String,
        takeoff: Map<String, Double> = emptyMap(),
        photoPaths: List<String> = emptyList(),
        useVision: Boolean = false,
        answerEffects: AnswerEffects = pendingAnswerEffects
    ) {
        if (session == null) {
            _specError.value = "No AI model is loaded. Open Model Manager and load a model before generating a scope."
            return
        }
        _specError.value = null
        pendingAnswerEffects = answerEffects
        pendingJob = PendingJob(name, brief, takeoff, photoPaths, useVision)
        _questionsLoading.value = true
        _progress.value = GenerationProgress("Planning project workflow phases & scope items...")
        viewModelScope.launch {
            try {
                val workflow = ScopeGenerator.generate(
                    projectName = name,
                    brief = brief,
                    takeoff = takeoff,
                    photoPaths = photoPaths,
                    session = session,
                    answerEffects = answerEffects,
                    allowDeterministicFallback = false,
                    useVision = useVision
                )
                _pendingScopeWorkflow.value = workflow
                persistentPendingScope = workflow
            } catch (t: Throwable) {
                Log.w("EstimatorVM", "LLM scope generation failed: ${t.message}")
                _pendingScopeWorkflow.value = null
                persistentPendingScope = null
                _specError.value = EstimatorErrorMapper.toUserSafeMessage(
                    t,
                    fallback = "Could not generate the scope of work right now. Please try again."
                )
            } finally {
                _questionsLoading.value = false
            }
        }
    }

    private suspend fun persistBuildStateAndTakeoff(
        buildState: EstimatorBuildState,
        workflow: ScopeWorkflow?
    ) {
        try {
            val stateWithWf = if (workflow != null) {
                buildState.copy(workflowJson = workflow.toJson().toString())
            } else {
                buildState
            }
            persistentBuildState = stateWithWf
            val now = System.currentTimeMillis()
            val existing = projectDao.get(stateWithWf.projectId)
            if (existing != null) {
                projectDao.upsert(
                    existing.copy(
                        brief = stateWithWf.buildFullNarrativeBrief(),
                        specJson = stateWithWf.toJson().toString(),
                        updatedAt = now
                    )
                )
            }
            // Always clear stale takeoff keys for this project before upserting current values
            takeoffDao.deleteAllForProject(stateWithWf.projectId)
            val rows = stateWithWf.measurements
                .filter { (_, v) -> v > 0.0 }
                .map { (k, v) ->
                    TakeoffInputEntity(
                        projectId = stateWithWf.projectId,
                        key = k,
                        value = v,
                        source = "user",
                        confidence = 1.0,
                        updatedAt = now
                    )
                }
            if (rows.isNotEmpty()) {
                takeoffDao.upsertAll(rows)
            }
        } catch (e: Exception) {
            Log.w("EstimatorVM", "Failed to persist build state & takeoff: ${e.message}")
        }
    }

    fun updateScopeWorkflow(workflow: ScopeWorkflow) {
        _pendingScopeWorkflow.value = workflow
        persistentPendingScope = workflow
        val curBuild = persistentBuildState
        if (curBuild != null && curBuild.projectId == workflow.projectId) {
            viewModelScope.launch(Dispatchers.IO) {
                persistBuildStateAndTakeoff(curBuild, workflow)
            }
        }
    }

    fun approveScopeAndCalculateCost(
        workflow: ScopeWorkflow,
        answerEffects: AnswerEffects = pendingAnswerEffects,
        session: LlmSession? = null
    ) {
        if (_generating.value) return
        _generating.value = true
        _progress.value = GenerationProgress("Calculating costs from approved scope items...", 0, 1)

        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val projectId = workflow.projectId
                val estimateId = UUID.randomUUID().toString()

                // 0. Rehydrate persisted structured takeoff + build state from Room (survives force-stop)
                val savedTakeoff = try {
                    takeoffDao.getForProject(projectId).associate { it.key to it.value }
                } catch (_: Exception) { emptyMap() }
                val persistedBuild = try {
                    val existingProj = projectDao.get(projectId)
                    existingProj?.specJson?.takeIf { it.isNotBlank() }?.let { rawJson ->
                        val obj = org.json.JSONObject(rawJson)
                        if (obj.has("originalBrief")) EstimatorBuildState.fromJson(obj) else null
                    }
                } catch (_: Exception) { null }
                val persistedEffects = persistedBuild?.toAnswerEffects(savedTakeoff)
                    ?: AnswerEffects(takeoff = savedTakeoff)

                val mergedEffects = AnswerEffects(
                    takeoff = persistedEffects.takeoff + answerEffects.takeoff,
                    forcePhases = persistedEffects.forcePhases + answerEffects.forcePhases,
                    excludePhases = persistedEffects.excludePhases + answerEffects.excludePhases,
                    notes = (persistedEffects.notes + answerEffects.notes).distinct(),
                    flags = persistedEffects.flags + answerEffects.flags,
                    raw = persistedEffects.raw + answerEffects.raw,
                    spec = answerEffects.spec ?: persistedEffects.spec
                )

                // 1. Upsert Project (preserve finalized build state + workflow)
                val finalBuild = (persistedBuild ?: persistentBuildState)?.copy(
                    workflowJson = workflow.toJson().toString(),
                    isComplete = true
                )
                val project = ProjectEntity(
                    id = projectId,
                    name = workflow.projectName,
                    brief = workflow.brief,
                    status = ProjectStatus.DRAFT,
                    priceRegion = "Portland, ME",
                    specJson = finalBuild?.toJson()?.toString() ?: workflow.toJson().toString(),
                    createdAt = now,
                    updatedAt = now
                )
                projectDao.upsert(project)

                // 2. Persist approved Scope Items to DB
                val scopeEntities = workflow.toEntities()
                scopeDao.deleteAllForProject(projectId)
                scopeDao.upsertAll(scopeEntities)

                // 3. Compute cost lines from approved scope items (preserving set timeline as fact)
                val durationDays = mergedEffects.takeoff[TakeoffKeys.DURATION_DAYS]?.takeIf { it > 0.0 }
                    ?: ScopeGenerator.findExplicitDuration(workflow.brief)
                    ?: mergedEffects.notes.firstNotNullOfOrNull { ScopeGenerator.findExplicitDuration(it) }
                    ?: persistedBuild?.durationDays?.takeIf { it > 0.0 }
                    ?: persistentBuildState?.durationDays?.takeIf { it > 0.0 }
                val profile = com.dmgallery.campfire.estimator.pdf.ContractorProfile.load(getApplication())
                val effectiveTakeoff = mergedEffects.takeoff.toMutableMap()
                if (durationDays != null && durationDays > 0.0 && TakeoffKeys.DURATION_DAYS !in effectiveTakeoff) {
                    effectiveTakeoff[TakeoffKeys.DURATION_DAYS] = durationDays
                }
                if (TakeoffKeys.MARKUP_PCT !in effectiveTakeoff) {
                    effectiveTakeoff[TakeoffKeys.MARKUP_PCT] = profile.defaultMarkupPct.coerceAtLeast(0.0)
                }
                if (profile.defaultTaxPct > 0.0 && (effectiveTakeoff[TakeoffKeys.TAX_PCT] ?: 0.0) <= 0.0) {
                    effectiveTakeoff[TakeoffKeys.TAX_PCT] = profile.defaultTaxPct
                }
                profile.tradeRateOverrides.forEach { (tradeKey, rate) ->
                    val canonicalKey = "${TakeoffKeys.LABOR_RATE}.${TaskLibrary.canonicalTradeKey(tradeKey)}"
                    if (rate > 0.0 && (effectiveTakeoff[canonicalKey] ?: 0.0) <= 0.0) {
                        effectiveTakeoff[canonicalKey] = rate
                    }
                }
                val effectiveEffects = mergedEffects.copy(takeoff = effectiveTakeoff)

                val costResult = ScopeCostCalculator.calculate(
                    projectId = projectId,
                    estimateId = estimateId,
                    scope = workflow,
                    costBookDao = costBookDao,
                    answerEffects = effectiveEffects,
                    session = session
                )

                // 4. Persist lines and fees
                lineDao.deleteAllForEstimate(estimateId)
                lineDao.upsertAll(costResult.lines)
                feeDao.deleteAllForEstimate(estimateId)
                feeDao.upsertAll(costResult.fees)

                // 5. Compute and persist estimate totals
                val sums = EstimateMath.summarize(costResult.lines, costResult.fees)
                estimateDao.upsert(
                    EstimateEntity(
                        id = estimateId,
                        projectId = projectId,
                        revision = 1,
                        kind = EstimateKind.ORIGINAL,
                        status = EstimateStatus.DRAFT,
                        title = "Original Estimate",
                        displayMode = DisplayMode.ITEMIZED,
                        hideMarkup = true,
                        subtotalMaterials = sums.materials,
                        subtotalLabor = sums.labor,
                        subtotalFees = sums.fees,
                        grandTotal = sums.grandTotal,
                        createdAt = now
                    )
                )
                projectDao.setTotals(projectId, sums.grandTotal, currentActualMaterialCost(projectId))

                // Attach any pending photos
                pendingJob?.photoPaths?.let { attachPhotos(projectId, it) }

                // 6. Clear pending scope and set pending review
                _pendingScopeWorkflow.value = null
                persistentPendingScope = null
                val generationResult = GenerationResult(
                    projectId = projectId,
                    estimateId = estimateId,
                    lines = costResult.lines,
                    fees = costResult.fees,
                    scopeItems = scopeEntities,
                    gaps = costResult.gaps,
                    warnings = costResult.warnings
                )

                _pendingReview.value = generationResult
                persistentPendingReview = generationResult
                prefs.edit()
                    .putString("pending_review_project_id", projectId)
                    .putString("pending_review_estimate_id", estimateId)
                    .apply()

                ProjectKbSync.syncProject(getApplication(), db, projectId)

                _progress.value = GenerationProgress("Ready for review", 1, 1)
            } catch (t: Throwable) {
                _progress.value = GenerationProgress(
                    EstimatorErrorMapper.toUserSafeMessage(t, fallback = "Could not finish calculating costs. Please try again.")
                )
            } finally {
                _generating.value = false
            }
        }
    }

    fun clearPendingScope() {
        _pendingScopeWorkflow.value = null
        persistentPendingScope = null
        pendingJob = null
        pendingAnswerEffects = AnswerEffects()
    }

    /**
     * Stage 0: extract structured JobSpec and let user confirm/edit it before asking questions.
     */
    fun extractSpecAndConfirm(
        session: LlmSession?,
        name: String,
        brief: String,
        takeoff: Map<String, Double>,
        photoPaths: List<String> = emptyList(),
        enableVision: Boolean = false
    ) {
        pendingJob = PendingJob(name, brief, takeoff, photoPaths, enableVision)
        _questionsLoading.value = true
        viewModelScope.launch {
            try {
                val result = SpecExtractor.extract(brief, session, photoPaths, enableVision)
                _pendingSpec.value = result.spec
                _specError.value = result.error?.let { EstimatorErrorMapper.sanitizeMessage(it) }
                pendingJob = pendingJob?.copy(spec = result.spec)
            } catch (t: Throwable) {
                val fallback = BriefFacts.extract(brief)
                _pendingSpec.value = fallback
                _specError.value = EstimatorErrorMapper.toUserSafeMessage(t, fallback = "Could not read all brief details. Review and continue.")
                pendingJob = pendingJob?.copy(spec = fallback)
            } finally {
                _questionsLoading.value = false
            }
        }
    }

    fun confirmSpec(spec: JobSpec, session: LlmSession?) {
        val job = pendingJob ?: return
        _pendingSpec.value = null
        _specError.value = null
        pendingJob = job.copy(spec = spec)
        proposeQuestions(
            session = session,
            name = job.name,
            brief = job.brief,
            takeoff = job.takeoff,
            photoPaths = job.photoPaths,
            enableVision = job.enableVision,
            spec = spec
        )
    }

    fun clearSpec() {
        _pendingSpec.value = null
        _specError.value = null
        pendingJob = null
    }

    /**
     * Stage 1: work out what's missing and ask about it.
     *
     * Runs the evidence engine to decide which trades are in play, builds the
     * deterministic question scaffold for those trades, then lets the model
     * rephrase and add job-specific gaps. Falls back to the scaffold alone if the
     * model is unavailable.
     */
    fun proposeQuestions(
        session: LlmSession?,
        name: String,
        brief: String,
        takeoff: Map<String, Double>,
        photoPaths: List<String> = emptyList(),
        enableVision: Boolean = false,
        spec: JobSpec = pendingJob?.spec ?: JobSpec()
    ) {
        pendingJob = PendingJob(name, brief, takeoff, photoPaths, enableVision, spec)
        _questionsLoading.value = true
        viewModelScope.launch {
            try {
                val inputs = TakeoffInputs(takeoff).withWorkContext(brief)
                val specPhases = spec.items.mapNotNull { item ->
                    when {
                        item.key.startsWith("shower.") || item.key.startsWith("plumb.") -> "Plumbing"
                        item.key.startsWith("drywall.") -> "Drywall"
                        item.key.startsWith("paint.") -> "Paint"
                        item.key.startsWith("framing.") -> "Framing"
                        item.key.startsWith("roof.") -> "Roofing"
                        item.key.startsWith("demo.") -> "Demo"
                        else -> null
                    }
                }
                val detected = (DeterministicScope.score(brief, inputs).map { it.phase } + specPhases).distinct()
                val set = if (session != null) {
                    val result = Clarifier(session).questions(
                        brief = brief,
                        phases = detected,
                        alreadyKnown = takeoff.keys,
                        enableModel = true,
                        spec = spec
                    )
                    android.util.Log.d("EstimatorViewModel", "proposeQuestions: usedModel=${result.usedModel}, error=${result.error}")
                    result.questions
                } else {
                    android.util.Log.d("EstimatorViewModel", "proposeQuestions: session is null, using scaffold")
                    val scaffold = QuestionEngine.scaffoldFor(detected, brief, spec)
                    QuestionSet(scaffold, intro = "A few quick checks before pricing.")
                }
                _questions.value = set
                persistentQuestions = set
                persistentPendingJob = pendingJob
            } catch (t: Throwable) {
                // Never block the user on question generation.
                val inputs = TakeoffInputs(takeoff).withWorkContext(brief)
                val detected = DeterministicScope.score(brief, inputs).map { it.phase }
                val fallbackSet = QuestionSet(QuestionEngine.scaffoldFor(detected, brief, spec))
                _questions.value = fallbackSet
                persistentQuestions = fallbackSet
                persistentPendingJob = pendingJob
            } finally {
                _questionsLoading.value = false
            }
        }
    }

    /** Clears the question stage without generating (user backed out). */
    fun clearQuestions() {
        _questions.value = null
        persistentQuestions = null
        persistentPendingJob = null
        pendingJob = null
        _pendingScopeWorkflow.value = null
        persistentPendingScope = null
    }

    /**
     * Stage 2: generate, folding the answers into scope and takeoff.
     */
    fun generateWithAnswers(session: LlmSession, answers: Map<String, Answer>) {
        val job = pendingJob
        val set = _questions.value
        if (job == null) return
        val effects = if (set != null) QuestionEngine.apply(set.questions, answers, job.spec) else AnswerEffects()
        _questions.value = null
        generateEstimate(
            session = session,
            name = job.name,
            brief = job.brief,
            takeoff = job.takeoff,
            photoPaths = job.photoPaths,
            enableVision = job.enableVision,
            answerEffects = effects,
            spec = effects.spec ?: job.spec
        )
    }

    fun generateEstimate(
        session: LlmSession,
        name: String,
        brief: String,
        takeoff: Map<String, Double>,
        photoPaths: List<String> = emptyList(),
        enableVision: Boolean = false,
        answerEffects: AnswerEffects = AnswerEffects(),
        spec: JobSpec = JobSpec(),
        resumedState: PipelineStateSnapshot? = null
    ) {
        if (_generating.value) return
        _generating.value = true
        viewModelScope.launch {
            try {
                val estimator = RecursiveEstimator(
                    llm = session,
                    projectDao = projectDao,
                    estimateDao = estimateDao,
                    lineDao = lineDao,
                    feeDao = feeDao,
                    scopeDao = scopeDao,
                    takeoffDao = takeoffDao,
                    runDao = runDao,
                    costBookDao = costBookDao,
                    onProgress = { _progress.value = it },
                    persistState = { snapshot -> PipelineState.save(runsDir, snapshot) }
                )
                val result = estimator.generate(
                    projectName = name,
                    brief = brief,
                    photoPaths = photoPaths,
                    userTakeoff = takeoff,
                    enableVision = enableVision,
                    answerEffects = answerEffects,
                    spec = spec,
                    resumedState = resumedState
                )
                pendingJob = null
                attachPhotos(result.projectId, photoPaths)
                if (answerEffects.notes.isNotEmpty()) {
                    val p = projectDao.get(result.projectId)
                    if (p != null) {
                        projectDao.upsert(
                            p.copy(brief = (p.brief + "\n\nScope decisions:\n" +
                                answerEffects.notes.joinToString("\n") { "• $it" }).trim())
                        )
                    }
                }
                PipelineState.delete(runsDir, result.projectId)
                _pendingReview.value = result
                persistentPendingReview = result
                prefs.edit()
                    .putString("pending_review_project_id", result.projectId)
                    .putString("pending_review_estimate_id", result.estimateId)
                    .apply()
            } catch (t: Throwable) {
                _progress.value = GenerationProgress(
                    EstimatorErrorMapper.toUserSafeMessage(t, fallback = "Estimate generation was interrupted. Please try again.")
                )
            } finally {
                _generating.value = false
            }
        }
    }

    fun hasSavedRun(): Boolean = PipelineState.getLatestUnfinished(runsDir) != null

    fun resumeGeneration(session: LlmSession) {
        val latest = PipelineState.getLatestUnfinished(runsDir) ?: return
        val snapshot = PipelineState.load(latest) ?: return
        generateEstimate(
            session = session,
            name = snapshot.projectName.ifBlank { "Estimate" },
            brief = snapshot.brief,
            takeoff = snapshot.answerEffects.takeoff,
            photoPaths = emptyList(),
            enableVision = false,
            answerEffects = snapshot.answerEffects,
            spec = snapshot.spec,
            resumedState = snapshot
        )
    }

    fun clearPendingReview() {
        _pendingReview.value = null
        persistentPendingReview = null
        prefs.edit()
            .remove("pending_review_project_id")
            .remove("pending_review_estimate_id")
            .apply()
    }

    fun openEstimateForReview(projectId: String, estimateId: String) {
        viewModelScope.launch {
            PipelineState.delete(runsDir, projectId)
            val lines = lineDao.getForEstimate(estimateId)
            val fees = feeDao.getForEstimate(estimateId)
            val res = GenerationResult(
                projectId = projectId,
                estimateId = estimateId,
                lines = lines,
                fees = fees,
                gaps = emptyList(),
                warnings = emptyList()
            )
            _pendingReview.value = res
            persistentPendingReview = res
            prefs.edit()
                .putString("pending_review_project_id", projectId)
                .putString("pending_review_estimate_id", estimateId)
                .apply()
        }
    }

    // ─── Review edits ────────────────────────────────────────────────────────

    fun updateLine(line: EstimateLineEntity) {
        viewModelScope.launch {
            lineDao.upsert(line)
            recompute(line.estimateId)
        }
    }

    fun updateDurationDays(estimateId: String, newDays: Double) {
        if (newDays <= 0.0) return
        viewModelScope.launch {
            val existing = lineDao.getForEstimate(estimateId)
            val repriced = EstimateMath.repriceLaborForDurationDays(existing, newDays)
            repriced.forEach { lineDao.upsert(it) }
            recompute(estimateId)
        }
    }

    fun deleteLine(line: EstimateLineEntity) {
        viewModelScope.launch {
            lineDao.delete(line.id)
            recompute(line.estimateId)
        }
    }

    fun addLine(estimateId: String, phase: String, description: String, qty: Double, unit: String, unitCost: Double) {
        viewModelScope.launch {
            val existing = lineDao.getForEstimate(estimateId)
            val order = (existing.maxOfOrNull { it.sortOrder } ?: 0) + 1
            lineDao.upsert(
                EstimateLineEntity(
                    id = UUID.randomUUID().toString(),
                    estimateId = estimateId,
                    phase = phase,
                    trade = Calculators.forPhase(phase)?.trade ?: "carpenter",
                    description = description,
                    qty = qty,
                    unit = unit,
                    materialUnitCost = unitCost,
                    materialTotal = Money.round(qty * unitCost),
                    source = LineSource.MANUAL,
                    confidence = 1.0,
                    sortOrder = order
                )
            )
            recompute(estimateId)
        }
    }

    fun updateFee(fee: EstimateFeeEntity) {
        viewModelScope.launch {
            feeDao.upsert(fee)
            recompute(fee.estimateId)
        }
    }

    fun deleteFee(fee: EstimateFeeEntity) {
        viewModelScope.launch {
            feeDao.delete(fee.id)
            recompute(fee.estimateId)
        }
    }

    fun addFee(
        estimateId: String,
        kind: String = FeeKinds.OTHER,
        label: String = "Custom Fee",
        ratePct: Double = 0.0,
        flatAmount: Double = 0.0,
        appliesTo: String = "subtotal",
        hiddenFromCustomer: Boolean = false
    ) {
        viewModelScope.launch {
            val existing = feeDao.getForEstimate(estimateId)
            val order = (existing.maxOfOrNull { it.sortOrder } ?: 0) + 10
            feeDao.upsert(
                EstimateFeeEntity(
                    id = UUID.randomUUID().toString(),
                    estimateId = estimateId,
                    kind = kind,
                    label = label,
                    ratePct = ratePct,
                    flatAmount = flatAmount,
                    appliesTo = appliesTo,
                    hiddenFromCustomer = hiddenFromCustomer,
                    sortOrder = order
                )
            )
            recompute(estimateId)
        }
    }

    fun deletePhase(estimateId: String, phase: String) {
        viewModelScope.launch {
            lineDao.deletePhase(estimateId, phase)
            recompute(estimateId)
        }
    }

    fun renamePhase(estimateId: String, oldPhase: String, newName: String) {
        viewModelScope.launch {
            val lines = lineDao.getForEstimate(estimateId).filter { it.phase == oldPhase }
            val updated = lines.map { it.copy(phase = newName) }
            lineDao.upsertAll(updated)
            recompute(estimateId)
        }
    }

    fun setDisplayMode(estimateId: String, mode: String) {
        viewModelScope.launch { estimateDao.setDisplayMode(estimateId, mode) }
    }

    fun setHideMarkup(estimateId: String, hide: Boolean) {
        viewModelScope.launch { estimateDao.setHideMarkup(estimateId, hide) }
    }

    /** Approve the estimate and promote the project out of draft. */
    fun saveEstimate(estimateId: String, projectId: String) {
        viewModelScope.launch {
            estimateDao.setStatus(estimateId, EstimateStatus.APPROVED, System.currentTimeMillis())
            projectDao.setStatus(projectId, ProjectStatus.ACTIVE)
            _pendingReview.value = null
        }
    }

    /** Approve quote with client details and file into an active project. */
    fun approveQuoteAndFileProject(
        estimateId: String,
        projectId: String,
        clientName: String,
        clientAddress: String
    ) {
        viewModelScope.launch {
            val p = projectDao.get(projectId)
            if (p != null) {
                projectDao.upsert(
                    p.copy(
                        clientName = clientName,
                        address = clientAddress,
                        status = ProjectStatus.ACTIVE,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            } else {
                projectDao.setStatus(projectId, ProjectStatus.ACTIVE)
            }
            estimateDao.setStatus(estimateId, EstimateStatus.APPROVED, System.currentTimeMillis())
            _pendingReview.value = null
            ProjectKbSync.syncProject(getApplication(), db, projectId)
        }
    }

    fun setProjectStatus(projectId: String, status: String) {
        viewModelScope.launch {
            projectDao.setStatus(projectId, status)
            ProjectKbSync.syncProject(getApplication(), db, projectId)
        }
    }

    private suspend fun recompute(estimateId: String) {
        val lines = lineDao.getForEstimate(estimateId)
        val fees = feeDao.getForEstimate(estimateId)
        val t = EstimateMath.summarize(lines, fees)
        estimateDao.setTotals(estimateId, t.materials, t.labor, t.fees, t.grandTotal)
        val est = estimateDao.get(estimateId)
        if (est != null) {
            projectDao.setTotals(est.projectId, t.grandTotal, currentActualMaterialCost(est.projectId))
        }
    }

    // ─── Scope ───────────────────────────────────────────────────────────────

    fun toggleScopeItem(item: ScopeItemEntity, done: Boolean) {
        viewModelScope.launch {
            scopeDao.setDone(item.id, done, if (done) System.currentTimeMillis() else null)
        }
    }

    fun updateScopeItem(item: ScopeItemEntity) {
        viewModelScope.launch { scopeDao.upsert(item) }
    }

    fun addScopeItem(projectId: String, phase: String, description: String, qty: Double = 0.0, unit: String = "") {
        viewModelScope.launch {
            val existing = scopeDao.getForProject(projectId)
            scopeDao.upsert(
                ScopeItemEntity(
                    id = UUID.randomUUID().toString(),
                    projectId = projectId,
                    phase = phase,
                    trade = Calculators.forPhase(phase)?.trade ?: "carpenter",
                    description = description,
                    qty = qty,
                    unit = unit,
                    sortOrder = (existing.maxOfOrNull { it.sortOrder } ?: 0) + 1,
                    origin = "manual"
                )
            )
        }
    }

    fun deleteScopeItem(item: ScopeItemEntity) {
        viewModelScope.launch { scopeDao.delete(item.id) }
    }

    // ─── Change orders ───────────────────────────────────────────────────────

    /** Clones the active estimate as a new revision so the original is preserved. */
    fun addChangeOrder(projectId: String, fromEstimateId: String, title: String = "Change Order") {
        viewModelScope.launch {
            val src = estimateDao.get(fromEstimateId) ?: return@launch
            val nextRev = (estimateDao.latestForProject(projectId)?.revision ?: src.revision) + 1
            val newId = UUID.randomUUID().toString()

            estimateDao.upsert(
                src.copy(
                    id = newId,
                    revision = nextRev,
                    kind = EstimateKind.CHANGE_ORDER,
                    status = EstimateStatus.DRAFT,
                    title = "$title $nextRev",
                    createdAt = System.currentTimeMillis(),
                    approvedAt = null
                )
            )
            // Line/fee rows are intentionally NOT copied: a change order is an
            // additive delta, so it starts empty and the screen shows it alongside
            // the original rather than duplicating the scope.
        }
    }

    // ─── Photos ──────────────────────────────────────────────────────────────

    fun attachPhotos(projectId: String, paths: List<String>) {
        if (paths.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val rows = paths.map { path ->
                val f = File(path)
                ProjectPhotoEntity(
                    id = UUID.randomUUID().toString(),
                    projectId = projectId,
                    filePath = path,
                    originalBytes = if (f.exists()) f.length() else 0L,
                    currentBytes = if (f.exists()) f.length() else 0L
                )
            }
            photoDao.upsertAll(rows)
        }
    }

    fun addPhoto(projectId: String, phase: String, path: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val f = File(path)
            photoDao.upsert(
                ProjectPhotoEntity(
                    id = UUID.randomUUID().toString(),
                    projectId = projectId,
                    phase = phase,
                    filePath = path,
                    originalBytes = if (f.exists()) f.length() else 0L,
                    currentBytes = if (f.exists()) f.length() else 0L
                )
            )
        }
    }

    /**
     * Downscales every photo on the project to reclaim storage. Originals are
     * replaced only after the compressed file is verified to exist, so a failed
     * write can never lose a photo.
     */
    fun compressPhotos(projectId: String, maxDimension: Int = 1600, quality: Int = 80) {
        viewModelScope.launch(Dispatchers.IO) {
            val photos = photoDao.getForProject(projectId)
            var allOk = true
            photos.filter { !it.compressed }.forEach { photo ->
                try {
                    val src = File(photo.filePath)
                    if (!src.exists()) { allOk = false; return@forEach }
                    val out = ImageCompressor.compress(src, maxDimension, quality)
                    if (out != null && out.exists() && out.length() > 0) {
                        photoDao.markCompressed(photo.id, out.length(), out.absolutePath)
                    } else {
                        allOk = false
                    }
                } catch (t: Throwable) {
                    allOk = false
                }
            }
            if (allOk) projectDao.setCompressed(projectId, true)
        }
    }

    // ─── Receipt → cost book ─────────────────────────────────────────────────

    /**
     * Feeds a tagged receipt item into the offline price database. Called after
     * the user confirms a receipt's items. Keeps a rolling median so a single
     * outlier purchase can't skew every future estimate.
     */
    fun recordPriceObservation(item: ReceiptItemEntity, vendor: String, region: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val key = item.costKey ?: return@launch
            val unitCost = if (item.qty > 0) item.lineTotal / item.qty else item.unitPrice
            if (unitCost <= 0.0) return@launch

            priceObsDao.insert(
                PriceObservationEntity(
                    id = UUID.randomUUID().toString(),
                    costKey = key,
                    unitCost = unitCost,
                    qty = item.qty,
                    vendor = vendor,
                    region = region,
                    observedAt = System.currentTimeMillis(),
                    receiptItemId = item.id
                )
            )

            val samples = priceObsDao.getRecent(key, 20)
            val costs = samples.map { it.unitCost }.sorted()
            val median = if (costs.isEmpty()) unitCost else costs[costs.size / 2]
            val existing = costBookDao.get(key)

            costBookDao.upsert(
                (existing ?: CostBookEntity(
                    key = key,
                    canonicalName = item.description.ifBlank { key },
                    unit = item.unit,
                    trade = "unknown"
                )).copy(
                    lastUnitCost = unitCost,
                    medianUnitCost = Money.round(median),
                    minUnitCost = costs.minOrNull() ?: unitCost,
                    maxUnitCost = costs.maxOrNull() ?: unitCost,
                    sampleCount = samples.size,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun currentActualMaterialCost(projectId: String): Double =
        withContext(Dispatchers.IO) { receiptItemDao.sumForProject(projectId) }

    fun selectProject(id: String?) {
        _selectedProjectId.value = id
        persistentSelectedProjectId = id
        if (id != null) {
            prefs.edit().putString("selected_project_id", id).apply()
        } else {
            prefs.edit().remove("selected_project_id").apply()
        }
    }

    private suspend fun deleteProjectInternal(projectId: String) {
        val estimates = estimateDao.getForProject(projectId)
        for (est in estimates) {
            lineDao.deleteAllForEstimate(est.id)
            feeDao.deleteAllForEstimate(est.id)
            estimateDao.delete(est.id)
        }
        scopeDao.deleteAllForProject(projectId)
        val photos = photoDao.getForProject(projectId)
        for (ph in photos) {
            try {
                val f = File(ph.filePath)
                if (f.exists()) f.delete()
            } catch (_: Exception) {}
        }
        photoDao.deleteAllForProject(projectId)
        takeoffDao.deleteAllForProject(projectId)
        runDao.deleteAllForProject(projectId)
        try { receiptItemDao.clearProject(projectId) } catch (_: Exception) {}
        try { receiptDao.clearDefaultProject(projectId) } catch (_: Exception) {}
        val projToDelete = projectDao.get(projectId)
        if (projToDelete != null) {
            ProjectKbSync.removeProjectNote(db, projToDelete.name)
        }
        projectDao.delete(projectId)
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            if (_selectedProjectId.value == projectId) {
                _selectedProjectId.value = null
                persistentSelectedProjectId = null
                prefs.edit().remove("selected_project_id").apply()
            }
            if (_pendingReview.value?.projectId == projectId) {
                clearPendingReview()
            }
            deleteProjectInternal(projectId)
        }
    }

    fun deleteAllProjects() {
        viewModelScope.launch {
            val allProjects = projectDao.getProjectsSync()
            for (p in allProjects) {
                deleteProjectInternal(p.id)
            }
            _selectedProjectId.value = null
            persistentSelectedProjectId = null
            prefs.edit().remove("selected_project_id").apply()
            clearPendingReview()
        }
    }

    // ─── DAO accessors for screen-level collection ───────────────────────────

    fun observeProject(id: String) = projectDao.observe(id)
    fun observeEstimate(estimateId: String) = estimateDao.observe(estimateId)
    fun observeEstimates(projectId: String) = estimateDao.observeForProject(projectId)
    fun observeLines(estimateId: String) = lineDao.observeForEstimate(estimateId)
    fun observeFees(estimateId: String) = feeDao.observeForEstimate(estimateId)
    fun observeScope(projectId: String) = scopeDao.observeForProject(projectId)
    fun observePhotos(projectId: String) = photoDao.observeForProject(projectId)
    fun observeReceipts() = receiptDao.observeAll()
    fun observeReceiptItems(receiptId: String) = receiptItemDao.observeForReceipt(receiptId)
    fun observeCostBook() = costBookDao.observeAll()

    suspend fun actualMaterialCost(projectId: String) = receiptItemDao.sumForProject(projectId)
}

/**
 * Photo compression helper. Kept separate so the project screen's Compress button
 * has one implementation, and so it can be swapped for an existing util if
 * Campfire already has one.
 */
object ImageCompressor {
    fun compress(src: File, maxDimension: Int = 1600, quality: Int = 80): File? {
        return try {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(src.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            while ((bounds.outWidth / sample) > maxDimension || (bounds.outHeight / sample) > maxDimension) {
                sample *= 2
            }
            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = android.graphics.BitmapFactory.decodeFile(src.absolutePath, opts) ?: return null

            val dir = File(src.parentFile ?: return null, "").apply { mkdirs() }
            val out = File(dir, "${src.nameWithoutExtension}_c.jpg")
            out.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, it) }
            bmp.recycle()
            if (out.exists() && out.length() > 0) out else null
        } catch (t: Throwable) {
            null
        }
    }
}
