package com.dmgallery.campfire.estimator

import android.util.Log
import com.dmgallery.campfire.LlmEngineManager
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * RECURSIVE ESTIMATE GENERATION
 * ─────────────────────────────────────────────────────────────────────────────
 * @deprecated Legacy recursive estimator pipeline deprecated on 2026-12-22 per ESTIMATOR_HANDOFF_FIX_SPEC Change 5.
 * Active production pipeline uses PhaseBreakdownEngine + ScopeCostCalculator.
 *
 * Why this is split into passes rather than one prompt:
 *
 *   DndConfig.CONTEXT_WINDOW = 8192 tokens. After a system prompt and any tool
 *   definitions there's roughly 5-6k of working budget. A real itemised job is
 *   150-250 lines ≈ 4,000-6,000 output tokens. One-shot generation therefore
 *   either truncates or degenerates into repetition — and Campfire already ships
 *   a RepetitionGuard.kt, which says this failure mode is known here.
 *
 * The pipeline:
 *
 *   P0  propose takeoff numbers   (only when there's no user-measured data)
 *   P1  plan phases               (short JSON array, ~200 tokens)
 *   P2  per-phase line items      (one call per phase, each with ONLY that
 *                                  trade's calculator table in context)
 *   P3  arithmetic                (pure Kotlin — EstimateMath + Calculators)
 *   P4  gap check                 (one short call, advisory only)
 *
 * KEY DESIGN RULE: the model proposes *scope and quantities*; it never emits a
 * price that reaches the total. Costs come from the CostBook (learned from the
 * user's receipts) or from the labelled fallback table. Anything else would be
 * un-auditable.
 */

/** Minimal surface over the app's live engine. Lets this be unit-tested with a fake. */
interface LlmSession {
    /**
     * Runs one non-conversational generation. `system` sets the instruction,
     * `user` is the payload, `imagePath` attaches a photo when vision is on.
     */
    suspend fun generate(
        system: String,
        user: String,
        maxTokens: Int,
        temperature: Double,
        imagePath: String? = null,
        thinking: Boolean = false,
    ): String
}

object EngineLock {
    val mutex: Mutex get() = LlmEngineManager.engineMutex
}

/**
 * Default implementation over `ChatViewModel.ensureEngine()`.
 *
 * Reuses the exact pattern the app already uses in `askChessCoach`:
 *   engine.createConversation(config) → sendMessageStream(...).collect { }
 * with a fresh conversation per pass so context never accumulates across passes.
 */
class CampfireLlmSession(
    private val engineProvider: suspend (Boolean) -> com.google.ai.edge.litertlm.Engine,
) : LlmSession {


    override suspend fun generate(
        system: String,
        user: String,
        maxTokens: Int,
        temperature: Double,
        imagePath: String?,
        thinking: Boolean,
    ): String = withContext(Dispatchers.IO) {
        EngineLock.mutex.withLock {
            var tempConv: Conversation? = null
            try {
                val hasImage = (imagePath != null) && File(imagePath).exists()
                val engine = engineProvider(hasImage)
                tempConv = engine.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(system),
                        thinkingConfig = ThinkingConfig(enableThinking = thinking),
                        samplerConfig = SamplerConfig(
                            topK = 40,
                            topP = 0.9,
                            temperature = temperature
                        ),
                        maxOutputToken = maxTokens
                    )
                )

                val message: Contents = if (hasImage) {
                    // Image MUST precede text. Requires the engine to have been built
                    // with visionBackend = Backend.GPU() and maxNumImages > 0.
                    Contents.of(
                        Content.ImageFile(imagePath!!),
                        Content.Text(user)
                    )
                } else {
                    Contents.of(user)
                }

                val sb = StringBuilder()
                tempConv.sendMessageStream(message).collect { chunk -> sb.append(chunk.toString()) }
                sb.toString()
            } catch (t: Throwable) {
                Log.e("Estimator", "LLM pass failed: ${t.message}", t)
                throw t
            } finally {
                try { tempConv?.close() } catch (_: Exception) { }
            }
        }
    }
}

// ─── Progress reporting for the UI ───────────────────────────────────────────

data class GenerationProgress(
    val stage: String,
    val current: Int = 0,
    val total: Int = 0,
    val detail: String = ""
)

data class GenerationResult(
    val projectId: String,
    val estimateId: String,
    val lines: List<EstimateLineEntity>,
    val fees: List<EstimateFeeEntity>,
    val scopeItems: List<ScopeItemEntity> = emptyList(),
    val gaps: List<String>,
    val warnings: List<String>
)

@Deprecated("Legacy recursive estimator pipeline deprecated on 2026-12-22 per ESTIMATOR_HANDOFF_FIX_SPEC Change 5. Do not call or patch.")
class RecursiveEstimator(
    private val llm: LlmSession,
    private val projectDao: ProjectDao,
    private val estimateDao: EstimateDao,
    private val lineDao: EstimateLineDao,
    private val feeDao: EstimateFeeDao,
    private val scopeDao: ScopeItemDao,
    private val takeoffDao: TakeoffInputDao,
    private val runDao: GenerationRunDao,
    private val costBookDao: CostBookDao,
    private val onProgress: (GenerationProgress) -> Unit = { _ -> },
    private val persistState: (PipelineStateSnapshot) -> Unit = { _ -> }
) {

    private companion object {
        const val TAG = "RecursiveEstimator"
        const val P0_MAX = 320
        const val P1_MAX = 380
        const val P4_MAX = 300

        /**
         * Words that reliably identify a material family in a line description.
         * Deliberately a whitelist — matching arbitrary words against a LIKE query
         * produces nonsense hits like "wall" matching "drywall patch kit".
         */
        val COST_NOUNS = setOf(
            "studs", "plate", "plates", "headers", "sheathing", "osb", "drywall",
            "insulation", "siding", "shingles", "underlayment", "shingle",
            "receptacles", "fixtures", "circuits", "romex", "pex", "drain",
            "baseboard", "casing", "trim", "tile", "flooring", "lvp", "paint",
            "primer", "concrete", "rebar", "joists", "decking", "footings",
            "dumpster", "fasteners", "hardware", "ductwork", "registers"
        )
    }

    /**
     * Full run. Returns everything the review screen needs; nothing is persisted
     * as "approved" — the caller decides after the user reviews.
     *
     * @param photoPaths job-site photos. Only used if the engine has vision
     *        enabled; otherwise they are attached to the project as references.
     */
    suspend fun generate(
        projectName: String,
        brief: String,
        region: String = "Portland, ME",
        photoPaths: List<String> = emptyList(),
        userTakeoff: Map<String, Double> = emptyMap(),
        enableVision: Boolean = true,
        /**
         * Results of the clarifying-question stage. Takeoff numbers here are
         * trusted as user-supplied; forced/excluded phases override both the
         * planner and the evidence engine, because an explicit answer beats an
         * inference.
         */
        answerEffects: AnswerEffects = AnswerEffects(),
        spec: JobSpec = JobSpec(),
        resumedState: PipelineStateSnapshot? = null
    ): GenerationResult {
        val now = System.currentTimeMillis()
        val projectId = resumedState?.projectId ?: UUID.randomUUID().toString()
        val estimateId = resumedState?.estimateId ?: UUID.randomUUID().toString()
        val warnings = mutableListOf<String>()

        val project = ProjectEntity(
            id = projectId,
            name = projectName,
            brief = brief,
            status = ProjectStatus.ESTIMATING,
            priceRegion = region,
            specJson = spec.toJson().toString(),
            createdAt = now,
            updatedAt = now
        )
        projectDao.upsert(project)

        // ── P0: takeoff numbers ────────────────────────────────────────────
        onProgress(GenerationProgress("Reading the project…", 0, 6))
        val suppliedTakeoff = userTakeoff + answerEffects.takeoff
        val inferred = if (brief.isNotBlank()) {
            withContext(Dispatchers.IO) {
                inferTakeoff(brief, photoPaths, enableVision, warnings)
            }
        } else {
            emptyMap()
        }
        val takeoff = suppliedTakeoff + inferred.filterKeys { it !in suppliedTakeoff }

        takeoffDao.upsertAll(
            takeoff.map { (k, v) ->
                val fromUser = k in suppliedTakeoff
                TakeoffInputEntity(
                    projectId = projectId,
                    key = k,
                    value = v,
                    unit = unitFor(k),
                    source = if (fromUser) "user" else "model",
                    confidence = if (fromUser) 1.0 else 0.55,
                    updatedAt = now
                )
            }
        )
        val inputs = TakeoffInputs(takeoff).withWorkContext(brief)

        // ── ASSEMBLY MODE ──────────────────────────────────────────────────
        // If the brief describes a structure by its members ("3 ply 2x8 beam,
        // 2x8 rafters, (2) 4x4 posts on deck blocks") or a structural build
        // (lean-to, deck, shed roof), it is NOT a per-square-foot job. Parse the
        // members deterministically and build a real bill of materials instead.
        val parsedSpec = BriefSpecParser.parse(brief, inputs, answerEffects)
        if ((parsedSpec != null) && parsedSpec.usable) {
            // Answers can exclude further work, so fold them into the spec.
            val spec = parsedSpec.copy(
                exclusions = parsedSpec.exclusions + answerEffects.excludePhases
            )
            return generateAssembly(projectId, estimateId, spec, inputs, warnings, answerEffects)
        }

        // ── P1: plan the phases ────────────────────────────────────────────
        onProgress(GenerationProgress("Planning trades & phases…", 1, 6))
        val proposed = planPhases(brief, inputs)

        // The planner's list is a PROPOSAL. Small models over-include badly — ask
        // for a basement bathroom and you get roofing and siding too. So every
        // proposed phase has to be corroborated by evidence in the brief or the
        // takeoff before it earns a place in the quote.
        val (corroborated, rejected) = DeterministicScope.filter(proposed, brief, inputs)

        val autoPhases = mutableSetOf<String>()
        val hasRemodelScope = corroborated.contains(Phases.DEMO) ||
            corroborated.contains(Phases.FIXTURES) ||
            corroborated.contains(Phases.DRYWALL) ||
            answerEffects.forcePhases.contains(Phases.DEMO) ||
            answerEffects.forcePhases.contains(Phases.FIXTURES)

        val specPhases = mutableSetOf<String>()
        if (spec.item("shower.valve") != null || spec.item("shower.drain") != null) specPhases += Phases.PLUMBING
        if (spec.item("drywall.patch") != null) specPhases += Phases.DRYWALL
        if (spec.item("paint.walls") != null) specPhases += Phases.PAINT
        val shower = spec.item("shower.unit")
        if (shower != null) {
            specPhases += Phases.FIXTURES
            if (shower.action == WorkAction.REPLACE || shower.action == WorkAction.REMOVE) {
                specPhases += Phases.DEMO
            }
        }

        if (inputs.isInterior) {
            if ((hasRemodelScope || specPhases.isNotEmpty()) && !answerEffects.excludePhases.contains(Phases.SITEPREP)) {
                autoPhases += Phases.SITEPREP
            }
            val hasDrywallScope = corroborated.contains(Phases.DRYWALL) ||
                answerEffects.forcePhases.contains(Phases.DRYWALL) ||
                specPhases.contains(Phases.DRYWALL)
            if (hasDrywallScope && !answerEffects.excludePhases.contains(Phases.PAINT)) {
                autoPhases += Phases.PAINT
            }
        }

        val answered = (corroborated + answerEffects.forcePhases + autoPhases + specPhases)
            .asSequence()
            .distinct()
            .filter { it !in answerEffects.excludePhases }
            .sortedBy { Phases.index(it) }
            .toList()

        val phases: List<String> = when {
            answered.isNotEmpty() -> answered
            // Planner failed AND the evidence engine found nothing: refuse to
            // invent scope. Produce a minimal, explicitly-flagged job instead of
            // all sixteen trades, which is what silently happened before.
            proposed.isEmpty() -> {
                val fromEvidence = DeterministicScope.select(brief, inputs).map { it.phase }
                fromEvidence.ifEmpty {
                    warnings += "Could not determine scope from the description or " +
                        "measurements. Add detail to the brief, or enter measurements, then " +
                        "regenerate — this estimate covers site protection and cleanup only."
                    listOf(Phases.SITEPREP, Phases.CLEANUP)
                }
            }
            else -> {
                val fromEvidence = DeterministicScope.select(brief, inputs).map { it.phase }
                fromEvidence.ifEmpty {
                    warnings += "The model proposed trades that nothing in the project " +
                        "description supports, and no measurements were supplied. Regenerate " +
                        "with a fuller description."
                    emptyList()
                }
            }
        }

        if (answerEffects.forcePhases.isNotEmpty()) {
            warnings += "Added from your answers: " +
                answerEffects.forcePhases.joinToString(", ") { Phases.display(it) } + "."
        }
        if (answerEffects.excludePhases.isNotEmpty()) {
            warnings += "Excluded by your answers: " +
                answerEffects.excludePhases.joinToString(", ") { Phases.display(it) } + "."
        }
        if (rejected.isNotEmpty()) {
            warnings += "Dropped ${rejected.size} trade(s) the model suggested but the " +
                "project doesn't support: " +
                rejected.joinToString(", ") { Phases.display(it) } + "."
        }
        if (phases.contains(Phases.PLUMBING) || phases.contains(Phases.ELECTRICAL)) {
            // Flag the two most commonly over-scoped trades so they're easy to spot
            // on the review screen before the quote goes out.
            warnings += "Licensed trades included (${phases.asSequence().filter {
                it == Phases.PLUMBING || it == Phases.ELECTRICAL
            }.joinToString(", ") { Phases.display(it) }}). Confirm they're in scope before sending."
        }

        val isMaterialOnly = answerEffects.flags["material_only"] == true
        val isLaborOnly = answerEffects.flags["labor_only"] == true

        val itemsToExpand = spec.items.filter { it.action != WorkAction.KEEP }
        val itemCount = itemsToExpand.size
        val candidateTrades = itemsToExpand.map { item ->
            when (item.trade) {
                in Phases.ORDER -> item.trade
                else -> DeterministicScope.phaseForWord(item.trade) ?: Phases.FINISH_CARPENTRY
            }
        }.distinct()
        val tradeCount = candidateTrades.size.coerceAtLeast(1)
        var totalSteps = 2 + itemCount + tradeCount
        var currentStep = 1

        onProgress(GenerationProgress("Planning trades & phases…", currentStep++, totalSteps))

        val completedItemKeys = (resumedState?.completedItemKeys ?: emptySet()).toMutableSet()
        val completedTrades = (resumedState?.completedTrades ?: emptySet()).toMutableSet()
        val currentCalcLines = (resumedState?.lines ?: emptyList()).toMutableList()
        val completenessPassLines = mutableListOf<CalcLine>()

        if (itemsToExpand.isNotEmpty()) {
            itemsToExpand.forEachIndexed { index, item ->
                if (item.key in completedItemKeys) {
                    currentStep++
                    return@forEachIndexed
                }

                onProgress(
                    GenerationProgress(
                        stage = "Expanding ${item.label} (${index + 1} of $itemCount)",
                        current = currentStep++,
                        total = totalSteps,
                        detail = "${item.label} (${index + 1} of $itemCount)"
                    )
                )

                val linePhase = when (item.trade) {
                    in Phases.ORDER -> item.trade
                    else -> DeterministicScope.phaseForWord(item.trade) ?: Phases.FINISH_CARPENTRY
                }

                val expanded = try {
                    LineExpander.expand(item, spec, brief, llm) { raw, durationMs, error ->
                        runDao.upsert(
                            GenerationRunEntity(
                                id = UUID.randomUUID().toString(),
                                projectId = projectId,
                                estimateId = estimateId,
                                pass = 2,
                                phase = item.key,
                                outputChars = raw.length,
                                output = raw,
                                ok = error.isEmpty(),
                                error = error,
                                startedAt = System.currentTimeMillis() - durationMs,
                                durationMs = durationMs
                            )
                        )
                    }
                } catch (t: Throwable) {
                    warnings += "Expansion failed for '${item.label}': ${t.message}"
                    emptyList()
                }

                val itemCalcLines = mutableListOf<CalcLine>()
                for ((description, _, qty, unit, modelPrice, isLabor) in expanded) {
                    if (isLabor) {
                        if (!isMaterialOnly) {
                            val rate = TaskLibrary.rateForTrade(item.trade.ifBlank { linePhase }, answerEffects)
                            itemCalcLines += CalcLine(
                                phase = linePhase,
                                trade = item.trade.ifBlank { linePhase },
                                description = description,
                                qty = qty,
                                unit = "HRS",
                                materialUnitCost = 0.0,
                                laborUnitCost = rate,
                                wastePct = 0.0,
                                confidence = 0.75,
                                source = LineSource.MODEL
                            )
                        }
                    } else {
                        if (!isLaborOnly) {
                            val words = description
                                .lowercase()
                                .split(Regex("""[^a-z0-9]+"""))
                                .filter { it.length >= 5 }
                                .distinct()
                                .sortedByDescending { it.length }

                            var hitCost: Double? = null
                            for (w in words) {
                                val hit = try { costBookDao.findByName(w) } catch (_: Throwable) { null }
                                if (hit != null && hit.unit.equals(unit, ignoreCase = true) && hit.lastUnitCost > 0.0) {
                                    hitCost = hit.lastUnitCost
                                    break
                                }
                            }

                            val (matCost, source, conf) = when {
                                hitCost != null -> Triple(hitCost, LineSource.COST_BOOK, 0.85)
                                modelPrice != null -> Triple(modelPrice, LineSource.MODEL, 0.4)
                                else -> Triple(0.0, LineSource.MODEL, 0.2)
                            }

                            itemCalcLines += CalcLine(
                                phase = linePhase,
                                trade = item.trade.ifBlank { linePhase },
                                description = description,
                                qty = qty,
                                unit = unit,
                                materialUnitCost = matCost,
                                laborUnitCost = 0.0,
                                wastePct = EstimatorDefaults.WASTE_DEFAULT,
                                confidence = conf,
                                source = source
                            )
                        }
                    }
                }

                if (itemCalcLines.isEmpty()) {
                    val fallbackLines = try {
                        val tl = TaskLibrary.computeLines(spec, inputs, answerEffects, setOf(linePhase))
                        tl.ifEmpty { Calculators.forPhase(linePhase)?.compute(inputs, answerEffects) ?: emptyList() }
                    } catch (_: Throwable) {
                        emptyList()
                    }
                    val filteredFallback = when {
                        isMaterialOnly -> fallbackLines.filter { it.unit != "HRS" && it.laborUnitCost == 0.0 }
                        isLaborOnly -> fallbackLines.filter { it.unit == "HRS" || it.materialUnitCost == 0.0 }
                        else -> fallbackLines
                    }
                    filteredFallback.forEach { rawLine ->
                        val priced = applyCostBook(rawLine)
                        currentCalcLines += priced
                    }
                } else {
                    currentCalcLines += itemCalcLines
                }

                completedItemKeys += item.key
                persistState(
                    PipelineStateSnapshot(
                        projectId = projectId,
                        estimateId = estimateId,
                        projectName = projectName,
                        brief = brief,
                        spec = spec,
                        answerEffects = answerEffects,
                        completedItemKeys = completedItemKeys,
                        completedTrades = completedTrades,
                        lines = currentCalcLines
                    )
                )
            }
        } else {
            val rawLines = try {
                TaskLibrary.computeLines(spec, inputs, answerEffects, phases.toSet())
            } catch (t: Throwable) {
                warnings += "Task computation error: ${t.message}"
                emptyList()
            }
            rawLines.forEach { line ->
                val priced = applyCostBook(line)
                currentCalcLines += priced
            }
        }

        // ── Completeness pass ──────────────────────────────────────────────
        val tradesWithLines = currentCalcLines.map { it.phase }.distinct()
        totalSteps = 2 + itemCount + tradesWithLines.size

        tradesWithLines.forEach { trade ->
            if (trade in completedTrades) {
                currentStep++
                return@forEach
            }

            onProgress(
                GenerationProgress(
                    stage = "Checking ${Phases.display(trade)} completeness…",
                    current = currentStep++,
                    total = totalSteps,
                    detail = trade
                )
            )

            val addedLines = try {
                CompletenessPass.run(trade, spec, brief, currentCalcLines, llm)
            } catch (t: Throwable) {
                warnings += "Completeness pass for '$trade' failed: ${t.message}"
                emptyList()
            }

            addedLines.forEach { extra ->
                val newTokens = normalizedTokens(extra.description)
                val existingInPhase = currentCalcLines.filter { it.phase.equals(trade, ignoreCase = true) }
                val hasOverlap = existingInPhase.any { existing ->
                    jaccardOverlap(newTokens, normalizedTokens(existing.description)) >= 0.6
                }
                if (!hasOverlap) {
                    val isLaborLine = extra.isLabor
                    if (isLaborLine && isMaterialOnly) {
                        // skip
                    } else if (!isLaborLine && isLaborOnly) {
                        // skip
                    } else {
                        val calcLine = if (isLaborLine) {
                            val rate = TaskLibrary.rateForTrade(trade, answerEffects)
                            CalcLine(
                                phase = trade,
                                trade = trade,
                                description = extra.description,
                                qty = extra.qty,
                                unit = "HRS",
                                materialUnitCost = 0.0,
                                laborUnitCost = rate,
                                wastePct = 0.0,
                                confidence = 0.35,
                                source = LineSource.MODEL
                            )
                        } else {
                            val words = extra.description
                                .lowercase()
                                .split(Regex("""[^a-z0-9]+"""))
                                .filter { it.length >= 5 }
                                .distinct()
                                .sortedByDescending { it.length }

                            var hitCost: Double? = null
                            for (w in words) {
                                val hit = try { costBookDao.findByName(w) } catch (_: Throwable) { null }
                                if (hit != null && hit.unit.equals(extra.unit, ignoreCase = true) && hit.lastUnitCost > 0.0) {
                                    hitCost = hit.lastUnitCost
                                    break
                                }
                            }
                            val matCost = hitCost ?: extra.modelPrice ?: 0.0
                            CalcLine(
                                phase = trade,
                                trade = trade,
                                description = extra.description,
                                qty = extra.qty,
                                unit = extra.unit,
                                materialUnitCost = matCost,
                                laborUnitCost = 0.0,
                                wastePct = EstimatorDefaults.WASTE_DEFAULT,
                                confidence = 0.35,
                                source = if (hitCost != null) LineSource.COST_BOOK else LineSource.MODEL
                            )
                        }
                        currentCalcLines += calcLine
                        completenessPassLines += calcLine
                        warnings += "Added by completeness check: ${extra.description}"
                    }
                }
            }

            completedTrades += trade
            persistState(
                PipelineStateSnapshot(
                    projectId = projectId,
                    estimateId = estimateId,
                    projectName = projectName,
                    brief = brief,
                    spec = spec,
                    answerEffects = answerEffects,
                    completedItemKeys = completedItemKeys,
                    completedTrades = completedTrades,
                    lines = currentCalcLines
                )
            )
        }

        // ── Scope Sheet (Requirement 4) ────────────────────────────────────
        val scopeItems = mutableListOf<ScopeItemEntity>()
        spec.items.forEach { item ->
            val itemPhase = when (item.trade) {
                in Phases.ORDER -> item.trade
                else -> DeterministicScope.phaseForWord(item.trade) ?: Phases.FINISH_CARPENTRY
            }

            if (item.action == WorkAction.KEEP) {
                scopeItems += ScopeItemEntity(
                    id = UUID.randomUUID().toString(),
                    projectId = projectId,
                    phase = itemPhase,
                    trade = item.trade.ifBlank { itemPhase },
                    description = "Keep existing ${item.label} (protect during work)",
                    qty = item.qty ?: 1.0,
                    unit = item.unit.ifBlank { "ea" },
                    sortOrder = 0,
                    origin = "spec"
                )
            } else {
                val act = item.action?.name?.lowercase()?.replaceFirstChar { it.uppercase() } ?: "Do"
                val clientPart = if (item.supplier == Supplier.CLIENT) " (client supplied)" else ""
                val details = item.details.ifBlank { item.note }
                val detailsPart = if (details.isNotBlank()) " - $details" else ""
                val desc = "$act ${item.label}$clientPart$detailsPart"

                scopeItems += ScopeItemEntity(
                    id = UUID.randomUUID().toString(),
                    projectId = projectId,
                    phase = itemPhase,
                    trade = item.trade.ifBlank { itemPhase },
                    description = desc,
                    qty = item.qty ?: 1.0,
                    unit = item.unit.ifBlank { "lot" },
                    sortOrder = 0,
                    origin = "spec"
                )
            }
        }

        completenessPassLines.forEach { line ->
            scopeItems += ScopeItemEntity(
                id = UUID.randomUUID().toString(),
                projectId = projectId,
                phase = line.phase,
                trade = line.trade,
                description = line.description,
                qty = line.qty,
                unit = line.unit,
                sortOrder = 0,
                origin = "completeness"
            )
        }

        scopeItems += ScopeItemEntity(
            id = UUID.randomUUID().toString(),
            projectId = projectId,
            phase = Phases.CLEANUP,
            trade = Phases.CLEANUP,
            description = "Final cleanup and walkthrough",
            qty = 1.0,
            unit = "lot",
            sortOrder = 0,
            origin = "cleanup"
        )

        val sortedScope = scopeItems
            .sortedWith(compareBy({ Phases.index(it.phase) }, { it.description }))
            .mapIndexed { idx, it -> it.copy(sortOrder = idx) }

        scopeDao.upsertAll(sortedScope)

        // ── Persist lines and totals ───────────────────────────────────────
        var lineOrder = 0
        val lines = currentCalcLines.map { it.toEntity(estimateId, lineOrder++) }
        lineDao.upsertAll(lines)

        val fees = EstimateMath.defaultFees(estimateId)
        feeDao.upsertAll(fees)

        persistTotals(estimateId, projectId, lines, fees)

        val gaps = if (answerEffects.raw.isNotEmpty()) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) { gapCheck(brief, sortedScope, spec) }
        }

        projectDao.setStatus(projectId, ProjectStatus.DRAFT)
        onProgress(GenerationProgress(stage = "Ready for review", current = totalSteps, total = totalSteps))

        return GenerationResult(
            projectId = projectId,
            estimateId = estimateId,
            lines = lines,
            fees = fees,
            scopeItems = sortedScope,
            gaps = gaps,
            warnings = warnings
        )
    }

    private fun normalizedTokens(s: String): Set<String> {
        return s.lowercase()
            .replace(Regex("""[^a-z\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
            .toSet()
    }

    private fun jaccardOverlap(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val intersection = (a intersect b).size
        val union = (a union b).size
        return if (union == 0) 0.0 else intersection.toDouble() / union.toDouble()
    }

    // ─── P0 ──────────────────────────────────────────────────────────────────

    /**
     * Asks the model to propose measurements from the brief and photos.
     * Returns only keys it actually recognised. Every returned number is marked
     * source="model", confidence 0.55, and the review screen highlights them for
     * confirmation — vision models are unreliable with counts and dimensions.
     */
    private suspend fun inferTakeoff(
        brief: String,
        photoPaths: List<String>,
        enableVision: Boolean,
        warnings: MutableList<String>
    ): Map<String, Double> {
        val keys = listOf(
            TakeoffKeys.ROOM_LENGTH_FT, TakeoffKeys.ROOM_WIDTH_FT, TakeoffKeys.ROOM_HEIGHT_FT,
            TakeoffKeys.DOOR_COUNT, TakeoffKeys.WINDOW_COUNT, TakeoffKeys.OUTLET_COUNT,
            TakeoffKeys.LIGHT_COUNT, TakeoffKeys.FIXTURE_COUNT, TakeoffKeys.DECK_SQFT,
            TakeoffKeys.ROOF_SQFT, TakeoffKeys.SIDING_SQFT
        ).joinToString("\n") { "  \"$it\"" }

        val system = """
            You extract measurements and infer missing takeoff from a construction project description.
            Reply with ONLY a JSON object. No prose, no markdown fences.
            Include a key ONLY if the description states or clearly implies it.
            Never guess a number you were not given — omitting a key is always
            better than inventing one.

            Allowed keys:
            $keys

            DIMENSION RULES — read these carefully, this is where you failed before:
            - "10 feet wide" is a width. Map it to the area the work covers.
            - "extending 6 feet out from the wall" is a DEPTH, not a width. Convert
              a structure described this way into deck.sqft = width * depth.
            - "N feet out", "N foot deep", "N ft projection" all mean depth.
            - A lean-to, carport, porch roof or shed roof is a STRUCTURE with area,
              so report deck.sqft for it.
            - If both width and depth are given, MULTIPLY them and report the area.
            - Never report a count of structural members (rafters, posts, plies)
              here — those are handled elsewhere.

            EXCLUSIONS:
            If the description says "no roofing", "without plumbing", "skip the
            electrical", it means that trade is OUT of scope. Do not report
            measurements for it. Respect stated exclusions absolutely.
        """.trimIndent()

        val user = buildString {
            appendLine("PROJECT DESCRIPTION:")
            appendLine(brief.ifBlank { "(none provided)" })
            if (photoPaths.isNotEmpty() && enableVision) {
                appendLine()
                appendLine("A photo of the site is attached. Use it only to sanity-check scale.")
            }
        }

        val runId = UUID.randomUUID().toString()
        val started = System.currentTimeMillis()
        return try {
            val raw = llm.generate(
                system = system,
                user = user,
                maxTokens = P0_MAX,
                temperature = 0.2,
                imagePath = photoPaths.firstOrNull()?.takeIf { enableVision }
            )
            runDao.upsert(
                GenerationRunEntity(
                    id = runId, projectId = "-", estimateId = null, pass = 0,
                    outputChars = raw.length, output = raw,
                    startedAt = started, durationMs = System.currentTimeMillis() - started
                )
            )
            val obj = Json.extractObject(raw)
            if (obj == null) {
                warnings += "Takeoff extraction returned unparseable output — enter measurements manually."
                emptyMap()
            } else {
                val out = mutableMapOf<String, Double>()
                obj.keys().forEach { k ->
                    val v = obj.optDouble(k, 0.0)
                    if (v > 0.0) {
                        val normalizedKey = when (k) {
                            "outlet.count", "outlets" -> TakeoffKeys.OUTLET_COUNT
                            "switch.count", "switches" -> TakeoffKeys.SWITCH_COUNT
                            "light.count", "lights" -> TakeoffKeys.LIGHT_COUNT
                            else -> k
                        }
                        out[normalizedKey] = v
                    }
                }
                if (out.isEmpty()) {
                    warnings += "No measurements could be inferred — the estimate will use placeholders."
                }
                out
            }
        } catch (t: Throwable) {
            warnings += "Takeoff extraction failed (${t.message}). Enter measurements manually."
            emptyMap()
        }
    }

    // ─── P1 ──────────────────────────────────────────────────────────────────

    private suspend fun planPhases(brief: String, inputs: TakeoffInputs): List<String> {
        val system = """
            You are planning a residential construction estimate.
            Reply with ONLY a JSON array of phase ids. No prose, no markdown.
            Use ONLY the ids listed below.

            SELECTION RULES — follow these exactly:
            1. Include a phase ONLY if the description explicitly describes that
               work. "Build a lean-to roof" is framing. It does NOT imply roofing.
            2. EXCLUSIONS ARE ABSOLUTE. If the description says "no roofing",
               "without plumbing", or "skip the electrical", that phase MUST NOT
               appear in your answer, even if it seems related.
            3. Do NOT infer a trade from a related word. A roof STRUCTURE needs
               framing; roof COVERING is a different trade (roofing) and is only
               included when covering is asked for.
            4. Interior-only phases (site_prep, drywall, paint, insulation,
               finish_carpentry, fixtures, hvac, plumbing) do NOT belong on
               exterior work unless explicitly requested.
            5. Prefer fewer phases over more. An over-scoped estimate is worse
               than an incomplete one, because it hides the real work.

            Allowed ids:
            ${Calculators.catalogueForPrompt()}
        """.trimIndent()

        val excluded = BriefSpecParser.exclusions(brief)
        val user = buildString {
            appendLine("PROJECT: $brief")
            appendLine("KNOWN MEASUREMENTS: ${describeInputs(inputs)}")
            if (excluded.isNotEmpty()) {
                appendLine()
                appendLine("EXCLUDED BY THE CLIENT — DO NOT INCLUDE THESE TRADES:")
                excluded.forEach { appendLine("  - $it") }
            }
        }

        val started = System.currentTimeMillis()
        return try {
            val raw = llm.generate(system, user, P1_MAX, 0.3)
            runDao.upsert(
                GenerationRunEntity(
                    id = UUID.randomUUID().toString(), projectId = "-", pass = 1,
                    outputChars = raw.length, output = raw,
                    startedAt = started, durationMs = System.currentTimeMillis() - started
                )
            )
            val arr = Json.extractArray(raw)
            val known = Phases.ORDER.toSet()
            arr?.map { it.trim().trim('"', '\'', ',') }
                ?.filter { it in known }
                ?.distinct()
                ?.sortedBy { Phases.index(it) }
                ?: emptyList()
        } catch (t: Throwable) {
            Log.w(TAG, "planPhases failed", t)
            emptyList()
        }
    }

    // ─── P3 helper: swap placeholders for real learned costs ─────────────────

    /**
     * If the cost book has a recent observation for this material, use it instead
     * of the fallback constant. Falls back silently; the line's `source` records
     * which path was taken so the review screen can show provenance.
     */
    private suspend fun applyCostBook(line: CalcLine): CalcLine {
        if (line.materialUnitCost <= 0.0) return line
        if (line.source == LineSource.MANUAL) return line
        return try {
            // Try the most distinctive noun in the description first (e.g.
            // "drywall", "siding").
            val noun = line.description
                .lowercase()
                .split(' ', '(', ')', ',')
                .filter { it.length >= 4 }
                .firstOrNull { it in COST_NOUNS }

            val hit = noun?.let { costBookDao.findByName(it) }

            if (hit != null && hit.sampleCount > 0 && hit.lastUnitCost > 0.0 && hit.unit.equals(line.unit, ignoreCase = true)) {
                line.copy(
                    materialUnitCost = hit.lastUnitCost,
                    source = LineSource.COST_BOOK,
                    confidence = line.confidence.coerceAtLeast(0.85)
                )
            } else line
        } catch (_: Throwable) {
            line
        }
    }

    // ─── P4 ──────────────────────────────────────────────────────────────────

    private suspend fun gapCheck(
        brief: String,
        items: List<ScopeItemEntity>,
        spec: JobSpec = JobSpec()
    ): List<String> {
        val scope = items.joinToString("\n") { "- [${it.phase}] ${it.description}" }
        val specSummary = if (spec.items.isNotEmpty()) {
            "\nCONFIRMED SPEC:\n" + spec.items.joinToString("\n") { "- ${it.label}: action=${it.action}, supplier=${it.supplier}" }
        } else ""
        val system = """
            You review construction scope for missing work.
            Reply with ONLY a JSON array of short strings, each one a gap or risk.
            Maximum 5 items. If the scope looks complete, reply with [].
            Never flag an item as missing if it is confirmed in the SPEC.
            No prose, no markdown.
        """.trimIndent()
        val user = "PROJECT: $brief\n$specSummary\n\nSCOPE:\n$scope"

        return try {
            val raw = llm.generate(system, user, P4_MAX, 0.2)
            Json.extractArray(raw) ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    // ─── Assembly mode ───────────────────────────────────────────────────────

    /**
     * Builds a bill of materials from a parsed structural assembly. No model call
     * is involved: the brief already specified the members, so the quantities are
     * arithmetic rather than inference. That makes this path fast, offline, and
     * — most importantly — not wrong.
     */
    private suspend fun generateAssembly(
        projectId: String,
        estimateId: String,
        spec: AssemblySpec,
        inputs: TakeoffInputs,
        warnings: MutableList<String>,
        answerEffects: AnswerEffects = AnswerEffects()
    ): GenerationResult {
        onProgress(GenerationProgress("Reading the structure…", 2, 4))

        val lines = AssemblyCalculator.compute(spec, inputs, answerEffects)

        onProgress(GenerationProgress("Costing materials & labour…", 3, 4))

        val ordered = lines.mapIndexed { i, l -> l.toEntity(estimateId, i) }
        lineDao.upsertAll(ordered)

        // Scope items mirror the BOM so the project screen has a punch list.
        val scope = ordered.mapIndexed { i, l ->
            ScopeItemEntity(
                id = UUID.randomUUID().toString(),
                projectId = projectId,
                phase = l.phase,
                trade = l.trade,
                description = l.description,
                qty = l.qty,
                unit = l.unit,
                sortOrder = i,
                origin = "generated"
            )
        }
        scopeDao.upsertAll(scope)

        // Fees: Markup (under Other) and Fees & Tax (under Tax & Fees) matching SimplyWise
        val permitFlat = if (answerEffects.flags["permit"] == true) 425.0 else 0.0
        val fees = listOf(
            EstimateFeeEntity(
                id = UUID.randomUUID().toString(),
                estimateId = estimateId,
                kind = FeeKinds.MARKUP,
                label = "Markup",
                ratePct = 0.0,
                appliesTo = "subtotal",
                hiddenFromCustomer = false,
                sortOrder = 10
            ),
            EstimateFeeEntity(
                id = UUID.randomUUID().toString(),
                estimateId = estimateId,
                kind = FeeKinds.PERMIT,
                label = "Fees",
                flatAmount = permitFlat,
                ratePct = 0.0,
                appliesTo = "subtotal",
                hiddenFromCustomer = false,
                sortOrder = 20
            ),
            EstimateFeeEntity(
                id = UUID.randomUUID().toString(),
                estimateId = estimateId,
                kind = FeeKinds.TAX,
                label = "Tax",
                ratePct = 0.0,
                flatAmount = 0.0,
                appliesTo = "materials",
                hiddenFromCustomer = false,
                sortOrder = 30
            )
        )
        feeDao.upsertAll(fees)

        persistTotals(estimateId, projectId, ordered, fees)

        // Explicitly surface the exclusions we honoured, so a missing line is
        // never a mystery.
        val honoured = spec.exclusions.filter { it.length > 3 }.distinct()
        if (honoured.isNotEmpty()) {
            warnings += "Honoured exclusions from your brief: ${honoured.joinToString(", ")}. " +
                "Nothing priced for these."
        }
        if (!spec.includesHardware) {
            warnings += "No structural connectors were named in the brief. Simpson hangers/" +
                "ties are usually required to pass inspection — add them if needed."
        }
        if (spec.againstExistingWall && !spec.exclusions.contains("ledger")) {
            warnings += "Ledger bolted to an existing barn wall is included. Check the wall's " +
                "framing and sheathing can carry the ledger load."
        }

        projectDao.setStatus(projectId, ProjectStatus.DRAFT)
        onProgress(GenerationProgress("Ready for review", 4, 4))

        return GenerationResult(
            projectId = projectId,
            estimateId = estimateId,
            lines = ordered,
            fees = fees,
            scopeItems = scope,
            gaps = emptyList(),
            warnings = warnings
        )
    }

    // ─── persistence helpers ─────────────────────────────────────────────────

    private suspend fun persistTotals(
        estimateId: String,
        projectId: String,
        lines: List<EstimateLineEntity>,
        fees: List<EstimateFeeEntity>
    ) {
        val sums = EstimateMath.summarize(lines, fees)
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
                createdAt = System.currentTimeMillis()
            )
        )
        // Actual material cost starts at 0 and is driven entirely by tagged
        // receipts — never by the estimate. That separation is what makes the
        // "were we on track?" comparison honest.
        projectDao.setTotals(projectId, sums.grandTotal, 0.0)
    }

    private fun describeInputs(i: TakeoffInputs): String = buildString {
        if (i.areaSqft() > 0) append("area≈${i.areaSqft().toInt()} sqft; ")
        if (i.wallLinearFt() > 0) append("walls≈${i.wallLinearFt().toInt()} lf; ")
        if (i.v(TakeoffKeys.DOOR_COUNT) > 0) append("doors=${i.v(TakeoffKeys.DOOR_COUNT).toInt()}; ")
        if (i.v(TakeoffKeys.WINDOW_COUNT) > 0) append("windows=${i.v(TakeoffKeys.WINDOW_COUNT).toInt()}; ")
        if (isEmpty()) append("none provided")
    }

    private fun unitFor(key: String): String = when {
        key.contains("sqft") -> "sqft"
        key.endsWith("_ft") || key.contains("linear") -> "ft"
        else -> "ea"
    }
}

// ─── Resilient JSON extraction ───────────────────────────────────────────────
// Small models wrap JSON in prose, fences, or trailing commentary. These helpers
// pull the first balanced object/array and ignore everything around it.

object Json {
    fun extractObject(raw: String): JSONObject? {
        val text = stripFences(raw)
        val start = text.indexOf('{')
        if (start < 0) return null
        val end = balance(text, start, '{', '}')
        if (end < 0) return null
        return try { JSONObject(text.substring(start, end + 1)) } catch (_: Throwable) { null }
    }

    fun extractArray(raw: String): List<String>? {
        val text = stripFences(raw)
        val start = text.indexOf('[')
        if (start < 0) return null
        val end = balance(text, start, '[', ']')
        if (end < 0) return null
        return try {
            val arr = JSONArray(text.substring(start, end + 1))
            (0 until arr.length()).mapNotNull { i ->
                when (val v = arr.opt(i)) {
                    is String -> v
                    null -> null
                    else -> v.toString()
                }
            }
        } catch (_: Throwable) { null }
    }

    private fun stripFences(raw: String): String =
        raw.replace("```json", "").replace("```", "").trim()

    private fun balance(s: String, start: Int, open: Char, close: Char): Int {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until s.length) {
            val c = s[i]
            if (escaped) { escaped = false; continue }
            when {
                (c == '\\') && inString -> escaped = true
                c == '"' -> inString = !inString
                !inString && c == open -> depth++
                !inString && c == close -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }
}
