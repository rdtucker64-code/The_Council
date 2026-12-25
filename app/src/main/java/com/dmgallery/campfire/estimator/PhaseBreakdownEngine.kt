package com.dmgallery.campfire.estimator

import android.util.Log
import java.util.UUID

/**
 * RECURSIVE PHASE BREAKDOWN ENGINE
 * ─────────────────────────────────────────────────────────────────────────────
 * Executes post-scope-approval recursive generation through each approved phase.
 *
 * For each phase:
 *  1. Identifies dimensional bulk work and passes it to [TradeFormulas].
 *  2. Evaluates action items and attaches required fasteners, adhesives, fittings,
 *     and consumables via [TradeRelations].
 *  3. Allocates single-man crew labor hours (Days * 8 hours) across the phases
 *     based on trade complexity.
 *  4. Prices materials against [CostBookDao] (user receipts) with fallback defaults.
 */
object PriceSanity {
    /**
     * Flags material unit prices that look like installed / service rates rather than
     * material-only costs (e.g. $45/sq ft drywall patch, $150 drain assembly).
     * Returns a plain-English warning string when suspicious, or null when plausible.
     */
    fun installedRateWarning(description: String, unit: String, unitCost: Double): String? {
        if (unitCost <= 0.0) return null
        val d = description.lowercase()
        if (LineNamer.isCustomerSupplied(d)) return null
        val u = CostBookMatcher.canonicalUnit(unit)
        return when {
            u == "sqft" && (d.contains("drywall") || d.contains("sheetrock") || d.contains("patch") || d.contains("backer")) && unitCost > 6.0 ->
                "${LineNamer.clean(description)}: ${Money.fmt(unitCost)}/sqft looks like an installed rate — confirm material-only price."
            u == "sqft" && (d.contains("paint") || d.contains("primer")) && unitCost > 3.0 ->
                "${LineNamer.clean(description)}: ${Money.fmt(unitCost)}/sqft looks like an installed rate — confirm material-only price."
            u == "sqft" && unitCost > 18.0 ->
                "${LineNamer.clean(description)}: ${Money.fmt(unitCost)}/sqft is unusually high for material-only — confirm price."
            (u == "ea" || u == "lot") && (d.contains("drain assembly") || d.contains("drain kit") || d.contains("shower drain") || d.contains("drain relocation") || d.contains("pvc drain")) && unitCost >= 100.0 ->
                "${LineNamer.clean(description)}: ${Money.fmt(unitCost)} looks like an installed rate — confirm material-only price."
            u == "lf" && !d.contains("beam") && !d.contains("lvl") && !d.contains("railing") && !d.contains("countertop") && !d.contains("cabinet") && unitCost > 35.0 ->
                "${LineNamer.clean(description)}: ${Money.fmt(unitCost)}/lf is unusually high for material-only — confirm price."
            else -> null
        }
    }
}

object PhaseBreakdownEngine {

    private const val TAG = "PhaseBreakdownEngine"

    data class BreakdownResult(
        val lines: List<EstimateLineEntity>,
        val fees: List<EstimateFeeEntity>,
        val warnings: List<String> = emptyList(),
        val gaps: List<String> = emptyList()
    )

    suspend fun breakdownAndPrice(
        projectId: String,
        estimateId: String,
        scope: ScopeWorkflow,
        costBookDao: CostBookDao,
        session: LlmSession? = null,
        answerEffects: AnswerEffects = AnswerEffects(),
        durationDays: Double? = null
    ): BreakdownResult {
        // Single deterministic pricing engine: approved scope always produces identical totals
        // regardless of whether an LLM session is loaded or unloaded.
        val lines = mutableListOf<EstimateLineEntity>()
        var sortOrder = 0

        val isMaterialOnly = answerEffects.flags["material_only"] == true
        val isLaborOnly = answerEffects.flags["labor_only"] == true

        val activePhases = scope.phases
            .filter { it.isIncluded && it.items.any { item -> item.isIncluded } }
            .sortedWith(compareBy<WorkflowPhase> { Phases.index(it.id) }.thenBy { it.order })

        // Deterministic excluded-concept filter for user-removed phases, unchecked tasks, and deleted removedItems
        val excludedDescriptions = scope.phases.flatMap { p ->
            if (!p.isIncluded) listOf(p.name) + p.items.map { it.description }
            else p.items.filter { !it.isIncluded }.map { it.description }
        } + scope.removedItems
        val activeScopeText = activePhases.joinToString(" ") { p ->
            p.name + " " + p.items.filter { it.isIncluded }.joinToString(" ") { it.description }
        }.lowercase()
        val excludedText = excludedDescriptions.joinToString(" ").lowercase()
        val trackedExcludedConcepts = listOf(
            "trim", "corner trim", "jamb", "j-channel", "j channel", "fascia", "soffit",
            "housewrap", "tyvek", "flashing", "gutter", "baseboard", "molding", "casing",
            "underlayment", "transition", "threshold", "paint", "primer", "caulk", "putty", "sanding"
        )
        val strictlyExcludedConcepts = if (excludedText.isBlank()) emptyList() else {
            trackedExcludedConcepts.filter { concept ->
                val regex = Regex("""\b${Regex.escape(concept)}s?\b""")
                regex.containsMatchIn(excludedText) && !regex.containsMatchIn(activeScopeText)
            }
        }
        fun isExcludedByUser(desc: String, phaseId: String = ""): Boolean {
            if (strictlyExcludedConcepts.isEmpty()) return false
            val d = desc.lowercase()
            val p = phaseId.lowercase()
            return strictlyExcludedConcepts.any { concept ->
                if (concept == "trim" && (p == Phases.FIXTURES || p == Phases.PLUMBING || d.contains("shower") || d.contains("faucet") || d.contains("valve") || d.contains("fixture"))) {
                    false
                } else if (concept == "primer" && (d.contains("pre-primed") || d.contains("preprimed") || d.contains("primed"))) {
                    false
                } else {
                    Regex("""\b${Regex.escape(concept)}s?\b""").containsMatchIn(d)
                }
            }
        }

        // Hard scope-wide flooring gate: if no approved phase/task is finish flooring, strip any flooring material lines
        val hasApprovedFlooringScope = activePhases.any { p ->
            Phases.isFinishFlooring(p.id, p.name) ||
                p.items.any { item -> item.isIncluded && Phases.isFinishFlooring(p.id, item.description) }
        }

        fun isPrepDemoOrCleanupPhase(phaseId: String): Boolean {
            val p = phaseId.lowercase()
            return p == Phases.SITEPREP || p == Phases.DEMO || p == Phases.CLEANUP ||
                p.contains("site_prep") || p.contains("demo") || p.endsWith("cleanup")
        }

        // Compute baseline task labor hours per phase
        val phaseTaskHours = activePhases.associate { phase ->
            val hrs = phase.items.filter { it.isIncluded }.sumOf {
                ScopeCostCalculator.estimateLaborHours(it, phase.id)
            }
            phase.id to hrs
        }
        val totalTaskHours = phaseTaskHours.values.sum()

        // 1. Single-Man Labor Allocation (durationDays * 8 is truth when supplied; 50% non-dominant cap when 2+ core phases)
        val hasConfirmedDuration = durationDays != null && durationDays > 0.0
        val allocatedHours = mutableMapOf<String, Double>()
        if (hasConfirmedDuration) {
            val totalLaborHours = Money.round(durationDays!! * 8.0) // 1-person crew baseline: D days * 8 hours
            val phaseWeights = computePhaseLaborWeights(activePhases)
            val weights = activePhases.associate { phase ->
                val w = if (totalTaskHours > 0.0) {
                    (phaseTaskHours[phase.id] ?: 0.0) / totalTaskHours
                } else {
                    phaseWeights[phase.id] ?: (1.0 / activePhases.size)
                }
                phase.id to w
            }.toMutableMap()

            // Cap cleanup phase share at <= 8% when 3+ phases exist with core work so cleanup never inflates on multi-day jobs
            val corePhases = activePhases.filter { !isPrepDemoOrCleanupPhase(it.id) }
            if (activePhases.size >= 3 && corePhases.isNotEmpty()) {
                val cleanupKeys = weights.keys.filter { it == Phases.CLEANUP || it.lowercase().contains("clean") || it.lowercase().contains("final") || it.lowercase().contains("handover") }
                for (ck in cleanupKeys) {
                    val cur = weights[ck] ?: continue
                    if (cur > 0.08) {
                        val excess = cur - 0.08
                        weights[ck] = 0.08
                        val receivers = weights.filter { it.key !in cleanupKeys }
                        val recSum = receivers.values.sum()
                        if (recSum > 0.0) {
                            for ((rk, rw) in receivers) {
                                weights[rk] = rw + excess * (rw / recSum)
                            }
                        }
                    }
                }
            }
            // When 2+ core trade phases exist across 3+ active phases, cap any single phase at 50% share
            if (activePhases.size >= 3 && corePhases.size >= 2) {
                repeat(3) {
                    val overCap = weights.filter { it.value > 0.50 }
                    if (overCap.isNotEmpty()) {
                        var excess = 0.0
                        for ((id, w) in overCap) {
                            excess += (w - 0.50)
                            weights[id] = 0.50
                        }
                        val uncapped = weights.filter { it.value < 0.50 }
                        val uncappedSum = uncapped.values.sum()
                        if (uncappedSum > 0.0 && excess > 0.0) {
                            for ((id, w) in uncapped) {
                                weights[id] = w + excess * (w / uncappedSum)
                            }
                        }
                    }
                }
            }

            // Assign rounded hours per phase, then apply exact rounding delta to the largest core phase
            val weightSum = weights.values.sum().coerceAtLeast(0.001)
            for (phase in activePhases) {
                val share = (weights[phase.id] ?: 0.0) / weightSum
                allocatedHours[phase.id] = Money.round(totalLaborHours * share).coerceAtLeast(0.5)
            }
            val currentSum = Money.round(allocatedHours.values.sum())
            val delta = Money.round(totalLaborHours - currentSum)
            if (delta != 0.0 && activePhases.isNotEmpty()) {
                val targetPhaseId = (corePhases.ifEmpty { activePhases })
                    .maxByOrNull { allocatedHours[it.id] ?: 0.0 }?.id ?: activePhases.last().id
                val adjusted = Money.round((allocatedHours[targetPhaseId] ?: 0.5) + delta)
                if (adjusted >= 0.5) {
                    allocatedHours[targetPhaseId] = adjusted
                }
            }
        } else {
            // Days unknown: bottom-up single-man task labor hours, explicitly labeled
            for (phase in activePhases) {
                val taskHours = phaseTaskHours[phase.id] ?: 0.0
                allocatedHours[phase.id] = if (taskHours > 0.0) Money.round(taskHours) else 4.0
            }
        }

        // Brief-level supply status (Round Five Fix 1 + Round Seven Fix 3): who supplies which PRIMARY is decided from the brief,
        // clarifier notes and answer flags — never from whether each task repeats "customer-supplied".
        val supplyContext = SupplyContext.from(scope.brief, answerEffects)
        val reuseContext = ReuseContext.from(scope.brief, answerEffects)
        val noNewJoists = ScopeGapAnalyzer.hasNoNewJoistsConstraint(scope.brief, answerEffects)
        val noNewLedger = ScopeGapAnalyzer.hasNoNewLedgerConstraint(scope.brief, answerEffects)
        val deckTakeoffResult = if (!isLaborOnly) {
            DeckTakeoff.compute(scope.brief, activePhases, answerEffects)
        } else {
            DeckTakeoff.DeckTakeoffResult(emptyList())
        }
        val deckLinesByPhase = deckTakeoffResult.lines.groupBy { it.phase }

        val exteriorWallResult = if (!isLaborOnly) {
            ExteriorWallTakeoff.compute(scope.brief, activePhases, answerEffects)
        } else {
            ExteriorWallTakeoff.WallTakeoffResult(emptyList())
        }
        val wallLinesByPhase = exteriorWallResult.lines.groupBy { it.phase }

        // Pre-load receipt cost book once for fast token-scored matching & unit conversion
        val costBookEntries = if (!isLaborOnly) CostBookMatcher.loadPricedEntries(costBookDao) else emptyList()

        // Identify non-formula tasks eligible for batched general LLM takeoff (when session != null)

        val formulaCache = mutableMapOf<String, List<CalcLine>?>()
        val unmatchedForLlm = linkedMapOf<String, MutableList<ScopeTaskItem>>()
        if (!isLaborOnly) {
            for (phase in activePhases) {
                val activeItems = phase.items.filter { it.isIncluded }
                for (item in activeItems) {
                    if (!ScopeCostCalculator.isMaterialRequired(item, phase.id)) continue
                    val fl = TradeFormulas.matchAndCompute(
                        description = item.description,
                        phase = phase.id,
                        answerEffects = answerEffects,
                        itemQty = item.qty,
                        itemUnit = item.unit
                    )
                    formulaCache[item.id] = fl
                    if ((fl == null || fl.isEmpty()) && !phase.id.contains("demo") && !phase.id.contains("clean")) {
                        unmatchedForLlm.getOrPut(phase.id) { mutableListOf() }.add(item)
                    }
                }
            }
        }

        val detIntake = BriefIntakeEngine.extractDeterministic(scope.brief, answerEffects.takeoff)
        val jsonTakeoffResult = if (!isLaborOnly && session != null && unmatchedForLlm.isNotEmpty()) {
            JsonTakeoffEngine.propose(
                brief = scope.brief,
                approvedScope = scope,
                facts = detIntake.facts,
                exclusions = detIntake.exclusions + excludedDescriptions,
                answerEffects = answerEffects,
                session = session
            )
        } else {
            JsonTakeoffEngine.JsonTakeoffResult(emptyList(), succeeded = false)
        }
        val validatedJsonTakeoff = if (jsonTakeoffResult.succeeded && jsonTakeoffResult.lines.isNotEmpty()) {
            TakeoffValidator.validateAndPrice(
                proposedLines = jsonTakeoffResult.lines,
                estimateId = estimateId,
                approvedScope = scope,
                facts = detIntake.facts,
                exclusions = detIntake.exclusions + excludedDescriptions,
                answerEffects = answerEffects,
                costBookEntries = costBookEntries
            )
        } else {
            null
        }

        val llmTakeoffResult = if (!isLaborOnly && session != null && unmatchedForLlm.isNotEmpty() && validatedJsonTakeoff == null) {
            LlmTakeoffEngine.extract(
                brief = scope.brief,
                unmatchedTasksByPhase = unmatchedForLlm,
                phaseNames = activePhases.associate { it.id to it.name },
                answerEffects = answerEffects,
                excludedDescriptions = excludedDescriptions,
                session = session
            )
        } else {
            LlmTakeoffEngine.TakeoffResult(emptyMap(), 0, succeeded = validatedJsonTakeoff != null)
        }

        // 2. Iterate through each phase
        for (phase in activePhases) {
            val activeItems = phase.items.filter { it.isIncluded }
            if (activeItems.isEmpty()) continue
            val trade = activeItems.firstOrNull { it.trade.isNotBlank() }?.trade ?: phase.id

            // A. Single-Man Labor Line for the entire phase (task-weighted blended rate for mixed-trade phases)
            if (!isMaterialOnly) {
                val phaseHoursTotal = allocatedHours[phase.id] ?: 4.0
                val laborHours = Money.round(phaseHoursTotal).coerceAtLeast(0.5)
                val taskWeightsAndRates = activeItems.map { item ->
                    val estHrs = ScopeCostCalculator.estimateLaborHours(item, phase.id).coerceAtLeast(0.25)
                    val rate = TaskLibrary.rateForTask(item, phase.id, answerEffects)
                    estHrs to rate
                }
                val distinctRates = taskWeightsAndRates.map { it.second }.distinct()
                val (tradeRate, laborTotal) = if (distinctRates.size == 1) {
                    val r = distinctRates.first()
                    r to Money.round(laborHours * r)
                } else {
                    val weightSum = taskWeightsAndRates.sumOf { it.first }.coerceAtLeast(0.01)
                    val blendedDollars = Money.round(
                        taskWeightsAndRates.sumOf { (h, r) -> (laborHours * (h / weightSum)) * r }
                    )
                    val effectiveRate = Money.round(blendedDollars / laborHours)
                    effectiveRate to blendedDollars
                }

                val laborDesc = if (hasConfirmedDuration) "Labor" else "Labor - est. from tasks, days not set"

                lines.add(
                    EstimateLineEntity(
                        id = UUID.randomUUID().toString(),
                        estimateId = estimateId,
                        phase = phase.id,
                        trade = trade,
                        description = laborDesc,
                        qty = laborHours,
                        unit = "HRS",
                        materialUnitCost = 0.0,
                        laborUnitCost = tradeRate,
                        wastePct = 0.0,
                        materialTotal = 0.0,
                        laborTotal = laborTotal,
                        source = LineSource.CALCULATOR,
                        confidence = 0.90,
                        sortOrder = sortOrder++
                    )
                )
            }

            // B. Material Lines for this phase
            if (!isLaborOnly) {
                val phaseCalcLines = mutableListOf<CalcLine>()
                val briefOrPhaseLower = (scope.brief + " " + activeItems.joinToString(" ") { it.description }).lowercase()
                val isBaseboardSalvagedInPhase = reuseContext.reuseTrim ||
                    ((phase.id == Phases.FINISH_CARPENTRY || phase.id == Phases.FLOORING || briefOrPhaseLower.contains("baseboard") || briefOrPhaseLower.contains("trim")) &&
                        (briefOrPhaseLower.contains("reinstall") || briefOrPhaseLower.contains("salvage") || briefOrPhaseLower.contains("reuse") || briefOrPhaseLower.contains("keep existing") || briefOrPhaseLower.contains("repurpose")))

                val unmappedLlmItems = llmTakeoffResult.majorByPhase[phase.id].orEmpty().toMutableList()

                // Check dimensional calculators, LLM takeoff, fallback & deterministic incidentals for each task
                for (item in activeItems) {
                    if (!ScopeCostCalculator.isMaterialRequired(item, phase.id)) {
                        continue
                    }
                    if (ScopeGapAnalyzer.isSuppressedByDeckConstraints(item, scope.brief, answerEffects)) {
                        continue
                    }

                    val descLower = item.description.lowercase()
                    val itemIsClientSupplied = LineNamer.isCustomerSupplied(item.description) ||
                        LineNamer.isCustomerSupplied(item.notes)
                    val preferCustomerLabel = LineNamer.prefersCustomerSuppliedLabel(item.description) ||
                        LineNamer.prefersCustomerSuppliedLabel(item.notes) ||
                        LineNamer.prefersCustomerSuppliedLabel(scope.brief) ||
                        answerEffects.flags["customer_supplied_fixtures"] == true ||
                        answerEffects.flags["homeowner_supplies_shower"] == true ||
                        answerEffects.raw["q_fixtures_supply"]?.contains("customer", ignoreCase = true) == true
                    val suppliedSuffix = if (preferCustomerLabel) "Customer supplied" else "Client Supplied"

                    val isFullClientSupplied = (itemIsClientSupplied ||
                        answerEffects.flags["client_supplies_materials"] == true ||
                        answerEffects.flags["client_supplies_${phase.id.lowercase()}"] == true) &&
                        answerEffects.flags["mixed_material_supply"] != true
                    val isMixedSupply = answerEffects.flags["mixed_material_supply"] == true
                    val itemNeedsMeasurement = !item.qtyKnown && ScopeCostCalculator.taskNeedsDimension(item, phase.id)
                    val isHardwareTask = ScopeCostCalculator.isHardwareOrAccessoryOnlyTask(item.description)

                    var resolvedMatName = ""
                    var resolvedMatUnit = ""
                    var resolvedMatQty = 0.0

                    // 1. Check exact dimensional formulas (e.g., 100 lnft framing, 400 sqft drywall)
                    val formulaLines = formulaCache[item.id]
                    if (formulaLines != null && formulaLines.isNotEmpty()) {
                        val adjustedFormulaLines = formulaLines.map { fl ->
                            val flIsPrimary = isPrimaryBulkMaterialKey(primaryMaterialCategoryKey(fl.description, phase.id))
                            if ((isFullClientSupplied || isMixedSupply) && flIsPrimary) {
                                fl.copy(
                                    description = if (LineNamer.isCustomerSupplied(fl.description)) fl.description else "${fl.description} - $suppliedSuffix",
                                    materialUnitCost = 0.0
                                )
                            } else {
                                fl
                            }
                        }
                        phaseCalcLines.addAll(adjustedFormulaLines)
                        resolvedMatName = formulaLines.firstOrNull()?.description ?: item.description
                    } else {
                        // 2. Non-formula item: check LLM takeoff for this phase/item first
                        val matchingLlmItem = unmappedLlmItems.firstOrNull { t ->
                            if (isHardwareTask && ScopeCostCalculator.isDoorOrWindowUnitDescription(t.description)) {
                                false
                            } else {
                                t.description.contains(item.description, ignoreCase = true) ||
                                item.description.contains(t.description, ignoreCase = true) ||
                                (t.searchTerm.isNotBlank() && item.description.contains(t.searchTerm, ignoreCase = true)) ||
                                (t.description.contains("osb", ignoreCase = true) && item.description.contains("osb", ignoreCase = true)) ||
                                (t.description.contains("sheath", ignoreCase = true) && item.description.contains("sheath", ignoreCase = true)) ||
                                (t.description.contains("siding", ignoreCase = true) && item.description.contains("siding", ignoreCase = true)) ||
                                (!isHardwareTask && t.description.contains("door", ignoreCase = true) && item.description.contains("door", ignoreCase = true)) ||
                                (!isHardwareTask && t.description.contains("window", ignoreCase = true) && item.description.contains("window", ignoreCase = true))
                            }
                        } ?: if (unmappedLlmItems.size == 1 && activeItems.count { ScopeCostCalculator.isMaterialRequired(it, phase.id) } == 1 &&
                            !(isHardwareTask && ScopeCostCalculator.isDoorOrWindowUnitDescription(unmappedLlmItems.first().description))
                        ) {
                            unmappedLlmItems.first()
                        } else null

                        if (matchingLlmItem != null) {
                            unmappedLlmItems.remove(matchingLlmItem)
                            val isPrimaryClientSupplied = isFullClientSupplied || isMixedSupply
                            val desc = if (isPrimaryClientSupplied && !LineNamer.isCustomerSupplied(matchingLlmItem.description)) {
                                "${matchingLlmItem.description} - $suppliedSuffix"
                            } else {
                                matchingLlmItem.description
                            }
                            val llmNeedsMeas = !isPrimaryClientSupplied && (matchingLlmItem.needsMeasurement || itemNeedsMeasurement)
                            phaseCalcLines.add(
                                CalcLine(
                                    phase = phase.id,
                                    trade = trade,
                                    description = desc,
                                    qty = if (llmNeedsMeas) 0.0 else matchingLlmItem.qty.coerceAtLeast(1.0),
                                    unit = matchingLlmItem.unit,
                                    materialUnitCost = if (isPrimaryClientSupplied) 0.0 else matchingLlmItem.estimatedUnitCost,
                                    laborUnitCost = 0.0,
                                    wastePct = 0.0,
                                    confidence = 0.80,
                                    source = LineSource.MODEL,
                                    searchTerm = matchingLlmItem.searchTerm,
                                    needsMeasurement = llmNeedsMeas
                                )
                            )
                            resolvedMatName = matchingLlmItem.description
                            resolvedMatUnit = matchingLlmItem.unit
                            resolvedMatQty = matchingLlmItem.qty
                        } else {
                            // Offline / prep / demo / cleanup fallback from ScopeCostCalculator
                            val (matName, matUnit, resolvedQty, defaultPrice) = ScopeCostCalculator.resolveMaterialRequirement(
                                item = item,
                                phaseId = phase.id,
                                contextBrief = scope.brief,
                                isPhaseSalvaged = isBaseboardSalvagedInPhase
                            )
                            val isPrimaryClientSupplied = isFullClientSupplied || (isMixedSupply && isPrimaryBulkMaterialKey(primaryMaterialCategoryKey(matName, phase.id)))
                            val matNeedsMeas = !isPrimaryClientSupplied && itemNeedsMeasurement
                            val matQty = if (matNeedsMeas) 0.0 else resolvedQty

                            if (matName.isNotBlank() && (matQty > 0.0 || matNeedsMeas)) {
                                phaseCalcLines.add(
                                    CalcLine(
                                        phase = phase.id,
                                        trade = trade,
                                        description = if (isPrimaryClientSupplied) "$matName - $suppliedSuffix" else matName,
                                        qty = matQty,
                                        unit = matUnit,
                                        materialUnitCost = if (isPrimaryClientSupplied) 0.0 else defaultPrice,
                                        laborUnitCost = 0.0,
                                        wastePct = if (phase.id in listOf(Phases.PAINT, Phases.DRYWALL, Phases.FRAMING, Phases.FLOORING) &&
                                            matUnit.lowercase() in setOf("sqft", "lf", "lbs")) EstimatorDefaults.WASTE_DEFAULT else 0.0,
                                        confidence = 0.80,
                                        source = LineSource.CALCULATOR,
                                        needsMeasurement = matNeedsMeas
                                    )
                                )
                            }
                            resolvedMatName = matName
                            resolvedMatUnit = matUnit
                            resolvedMatQty = matQty
                        }
                    }

                    // 3. DETERMINISTIC INCIDENTALS (`TradeRelations.findIncidentalItems`) run for non-formula items (formulas include their own incidentals)
                    if (formulaLines == null || formulaLines.isEmpty()) {
                        val incidentalTrigger = if (resolvedMatName.isNotBlank()) {
                            "$resolvedMatName ${item.description}".trim()
                        } else if (descLower.contains("baseboard") || descLower.contains("trim") || descLower.contains("molding")) {
                            "baseboard trim ${item.description}".trim()
                        } else {
                            item.description
                        }

                        if (incidentalTrigger.isNotBlank()) {
                            // Never fabricate 80 lf for unmeasured/lot tasks; default unknown quantities to 1.0 lot
                            val triggerQty = when {
                                resolvedMatQty > 0.0 -> resolvedMatQty
                                item.qtyKnown && item.qty > 0.0 -> item.qty
                                else -> 1.0
                            }
                            val triggerUnit = when {
                                resolvedMatUnit.isNotBlank() -> resolvedMatUnit
                                item.qtyKnown && item.unit.isNotBlank() -> item.unit
                                else -> "lot"
                            }
                            val isMeasuredTrigger = item.qtyKnown && item.qty > 0.0 &&
                                item.unit.lowercase().trim() !in setOf("lot", "hrs", "hours", "hr")
                            val isNoPaintBrief = Regex("""\bno\s+paint(?:ing)?\b""").containsMatchIn(scope.brief.lowercase())
                            val relationEffects = if (isNoPaintBrief && Phases.PAINT !in answerEffects.excludePhases) {
                                answerEffects.copy(excludePhases = answerEffects.excludePhases + Phases.PAINT)
                            } else {
                                answerEffects
                            }

                            val incidentals = TradeRelations.findIncidentalItems(incidentalTrigger, phase.id, triggerQty, triggerUnit, relationEffects)
                                .map { it.copy(fromMeasuredScope = isMeasuredTrigger) }
                            phaseCalcLines.addAll(incidentals)
                        }
                    }
                }

                // Add any remaining unmapped LLM major items for this phase
                if (unmappedLlmItems.isNotEmpty()) {
                    val isPhaseClientSupplied = answerEffects.flags["client_supplies_materials"] == true ||
                        answerEffects.flags["mixed_material_supply"] == true ||
                        answerEffects.flags["client_supplies_${phase.id.lowercase()}"] == true
                    for (t in unmappedLlmItems) {
                        if (phaseCalcLines.none { it.description.contains(t.description, ignoreCase = true) || t.description.contains(it.description, ignoreCase = true) }) {
                            val desc = if (isPhaseClientSupplied && !t.description.contains("client supplied", ignoreCase = true)) {
                                "${t.description} - Client Supplied"
                            } else {
                                t.description
                            }
                            phaseCalcLines.add(
                                CalcLine(
                                    phase = phase.id,
                                    trade = trade,
                                    description = desc,
                                    qty = if (t.needsMeasurement) 0.0 else t.qty,
                                    unit = t.unit,
                                    materialUnitCost = if (isPhaseClientSupplied) 0.0 else t.estimatedUnitCost,
                                    laborUnitCost = 0.0,
                                    wastePct = 0.0,
                                    confidence = 0.80,
                                    source = LineSource.MODEL,
                                    searchTerm = t.searchTerm,
                                    needsMeasurement = t.needsMeasurement
                                )
                            )
                        }
                    }
                }

                // Inject deterministic DeckTakeoff lines for this phase (Round Seven Fix 4)
                val phaseDeckLines = deckLinesByPhase[phase.id].orEmpty()
                if (phaseDeckLines.isNotEmpty()) {
                    // Remove weaker fallback duplicates of posts/blocks/hangers/lags/generic framing lumber that DeckTakeoff covers cleanly
                    val deckKeys = phaseDeckLines.map { LineNamer.canonicalIncidentalKey(it.description) ?: it.description.lowercase() }.toSet()
                    phaseCalcLines.removeAll { existing ->
                        val d = existing.description.lowercase()
                        val isGenericFramingFallback = d == "framing materials & lumber" ||
                            d == "hardware and components" ||
                            d == "project materials and supplies allowance" ||
                            d.startsWith("framing lumber and backing")
                        val isReplacedByDeck = (d.contains("joist hanger") && phaseDeckLines.any { it.description.contains("joist hanger", ignoreCase = true) }) ||
                            (d.contains("deck block") && phaseDeckLines.any { it.description.contains("deck block", ignoreCase = true) }) ||
                            (d.contains("4x4") && d.contains("post") && !d.contains("railing") && phaseDeckLines.any { it.description.contains("4 in. x 4 in.", ignoreCase = true) }) ||
                            (d.contains("2x8") && !d.contains("hanger") && phaseDeckLines.any { it.description.contains("2x8", ignoreCase = true) })
                        isGenericFramingFallback || isReplacedByDeck ||
                            (LineNamer.canonicalIncidentalKey(existing.description) in deckKeys && existing.source == LineSource.CALCULATOR && !existing.fromMeasuredScope)
                    }
                    phaseCalcLines.addAll(phaseDeckLines)
                }

                // Inject deterministic ExteriorWallTakeoff lines for this phase (Round Eight Fix 6)
                val phaseWallLines = wallLinesByPhase[phase.id].orEmpty()
                if (phaseWallLines.isNotEmpty()) {
                    phaseCalcLines.removeAll { existing ->
                        val d = existing.description.lowercase()
                        val isGenericWallFallback = d == "framing materials & lumber" ||
                            d == "hardware and components" ||
                            d == "project materials and supplies allowance" ||
                            d.startsWith("framing lumber and backing")
                        val isWeakWallDuplicate = (d.contains("stud") || d.contains("2x6") || d.contains("2x4") ||
                            d.contains("osb") || d.contains("sheathing") || d.contains("plate") ||
                            d.contains("16d") || d.contains("framing nail") || d.contains("8d") || d.contains("sheathing nail")) &&
                            (existing.source != LineSource.MODEL || existing.qty <= 5.0 || d.contains("tapcon") || d.contains("anchor"))
                        val isExcludedSillOrAnchor = exteriorWallResult.noPtSill &&
                            (d.contains("anchor") || d.contains("tapcon") || d.contains("pt sill") || d.contains("pressure-treated sill"))
                        val isExcludedHeader = exteriorWallResult.excludeHeaders && d.contains("header")
                        val isExcludedInterior = exteriorWallResult.exteriorOnly && (d.contains("2x4") || d.contains("interior wall") || d.contains("partition"))
                        isGenericWallFallback || isWeakWallDuplicate || isExcludedSillOrAnchor || isExcludedHeader || isExcludedInterior
                    }
                    phaseCalcLines.addAll(phaseWallLines)
                }

                // Consolidated Primary Material Deduplication before pricing against CostBookDao
                val preferCustomerPhaseLabel = LineNamer.prefersCustomerSuppliedLabel(scope.brief) ||
                    answerEffects.flags["customer_supplied_fixtures"] == true ||
                    answerEffects.flags["homeowner_supplies_shower"] == true ||
                    answerEffects.flags["customer_supplied_decking"] == true ||
                    answerEffects.flags["customer_supplied_railings"] == true ||
                    answerEffects.raw["q_fixtures_supply"]?.contains("customer", ignoreCase = true) == true
                val phaseSuppliedSuffix = if (preferCustomerPhaseLabel) "Customer supplied" else "Client Supplied"

                val hasNamedFramingInPhase = phaseCalcLines.any {
                    val d = it.description.lowercase()
                    (d.contains("2x8") || d.contains("2x10") || d.contains("2x12") || d.contains("4 in. x 4 in.") || d.contains("4x4")) &&
                        !d.contains("hanger")
                }

                val distinctLines = consolidatePhaseMaterialLines(phaseCalcLines, phase.id)
                    .map { PackageSizing.finalize(it) }
                    .filterNot {
                        val d = it.description.lowercase()
                        val isSuppressedJoist = noNewJoists && d.contains("joist") && !d.contains("hanger")
                        val isSuppressedLedger = noNewLedger && d.contains("ledger")
                        val isDuplicateGenericFraming = hasNamedFramingInPhase && d == "framing materials & lumber"
                        isExcludedByUser(it.description, phase.id) ||
                            isProtectionMaterialLine(it.description) ||
                            (!hasApprovedFlooringScope && isFlooringMaterialLine(it.description)) ||
                            isSuppressedJoist ||
                            isSuppressedLedger ||
                            isDuplicateGenericFraming
                    }
                for (calcLine in distinctLines) {
                    val primaryKey = primaryMaterialCategoryKey(calcLine.description, phase.id)
                    val isPrimaryBulk = isPrimaryBulkMaterialKey(primaryKey)
                    val fixtureSuppliedByCustomer = primaryKey == "primary_fixtures_bulk" && (
                        answerEffects.flags["homeowner_supplies_shower"] == true ||
                            answerEffects.flags["customer_supplied_fixtures"] == true
                        )
                    val primarySuppliedByClient = answerEffects.flags["client_supplies_materials"] == true ||
                        answerEffects.flags["mixed_material_supply"] == true ||
                        answerEffects.flags["client_supplies_${phase.id.lowercase()}"] == true ||
                        fixtureSuppliedByCustomer
                    val isUnderlaymentSuppliedByClient = (calcLine.description.contains("underlayment", ignoreCase = true) || calcLine.description.contains("vapor barrier", ignoreCase = true)) &&
                        (answerEffects.flags["client_supplies_underlayment"] == true || answerEffects.raw["q_underlayment"] == "und_client" || answerEffects.raw["q_flooring_companions"] == "flooring_comp_client")
                    val isTransitionSuppliedByClient = (calcLine.description.contains("transition", ignoreCase = true) || calcLine.description.contains("threshold", ignoreCase = true)) &&
                        (answerEffects.flags["client_supplies_transitions"] == true || answerEffects.raw["q_transitions"] == "trans_client" || answerEffects.raw["q_flooring_companions"] == "flooring_comp_client")

                    val isClientSupplied = LineNamer.isCustomerSupplied(calcLine.description) ||
                        supplyContext.suppliesLine(calcLine.description) ||
                        (isPrimaryBulk && primarySuppliedByClient) ||
                        isUnderlaymentSuppliedByClient ||
                        isTransitionSuppliedByClient

                    val rawDisplay = if (isClientSupplied && !LineNamer.isCustomerSupplied(calcLine.description)) {
                        "${calcLine.description} - $phaseSuppliedSuffix"
                    } else {
                        calcLine.description
                    }
                    val displayDesc = LineNamer.clean(rawDisplay)

                    if (isProtectionMaterialLine(displayDesc)) continue
                    if (!hasApprovedFlooringScope && isFlooringMaterialLine(displayDesc)) continue

                    val isOwnedLine = calcLine.owned
                    val isExcludedLine = calcLine.excludeFromTotal || isOwnedLine

                    var effectiveQty = calcLine.qty
                    var effectiveUnit = calcLine.unit
                    var unitCost: Double
                    var source: String
                    var priceUnverified = false

                    if (isClientSupplied) {
                        unitCost = 0.0
                        source = calcLine.source
                        priceUnverified = false
                    } else {
                        val cbMatch = CostBookMatcher.match(
                            searchTerm = calcLine.searchTerm,
                            itemDescription = displayDesc,
                            requestedQty = calcLine.qty,
                            requestedUnit = calcLine.unit,
                            entries = costBookEntries
                        )
                        if (cbMatch != null) {
                            unitCost = cbMatch.unitCost
                            effectiveQty = cbMatch.effectiveQty
                            effectiveUnit = cbMatch.effectiveUnit
                            source = LineSource.COST_BOOK
                            // Unverified placeholder seeds stay visibly unverified until Ryan updates them from a receipt (sampleCount > 1)
                            priceUnverified = cbMatch.matchedEntry.key in CostBookDefaults.UNVERIFIED_PLACEHOLDER_KEYS &&
                                cbMatch.matchedEntry.sampleCount <= 1
                        } else {
                            // Legacy single-token fallback when costBookEntries is empty (e.g. mock DAOs in older tests)
                            val legacyPrice = if (costBookEntries.isEmpty() && calcLine.materialUnitCost > 0.0) {
                                ScopeCostCalculator.lookupCostBookPrice(displayDesc, calcLine.unit, costBookDao, calcLine.materialUnitCost)
                            } else null
                            if (legacyPrice != null) {
                                unitCost = legacyPrice
                                source = LineSource.COST_BOOK
                                priceUnverified = false
                            } else {
                                unitCost = calcLine.materialUnitCost
                                source = calcLine.source
                                priceUnverified = !isExcludedLine
                            }
                        }
                    }

                    // Cap unverified hardware / generic allowance fallbacks so small hardware tasks never bill whole-unit prices
                    // Exempt specialty deck fasteners (stainless/coated/hidden), structural lags, joist hangers, and stair allowances.
                    val isExemptSpecialtyLine = displayDesc.contains("stainless", ignoreCase = true) ||
                        displayDesc.contains("deck screw", ignoreCase = true) ||
                        displayDesc.contains("hidden deck fastener", ignoreCase = true) ||
                        displayDesc.contains("structural wood screw", ignoreCase = true) ||
                        displayDesc.contains("lag screw", ignoreCase = true) ||
                        displayDesc.contains("joist hanger", ignoreCase = true) ||
                        displayDesc.contains("stair", ignoreCase = true)
                    if (!isClientSupplied && source != LineSource.COST_BOOK && !isExemptSpecialtyLine) {
                        if (ScopeCostCalculator.isHardwareOrAccessoryOnlyTask(displayDesc) && unitCost > ScopeCostCalculator.HARDWARE_ALLOWANCE_CAP) {
                            unitCost = ScopeCostCalculator.HARDWARE_ALLOWANCE_CAP
                            priceUnverified = true
                        } else if (displayDesc.contains("allowance", ignoreCase = true) && unitCost > ScopeCostCalculator.GENERIC_ALLOWANCE_CAP) {
                            unitCost = ScopeCostCalculator.GENERIC_ALLOWANCE_CAP
                            priceUnverified = true
                        }
                    }

                    // Price sanity check: flag installed-rate / absurd unit prices as unverified,
                    // and normalize inflated $100+ MODEL shower drain assemblies to material-only PVC DWV assortment (Round Eight Fix 5)
                    val sanityWarning = if (!isClientSupplied && !isExcludedLine && source != LineSource.COST_BOOK) {
                        PriceSanity.installedRateWarning(displayDesc, effectiveUnit, unitCost)
                    } else null
                    var resolvedDisplayDesc = displayDesc
                    if (sanityWarning != null) {
                        priceUnverified = true
                        val dLower = displayDesc.lowercase()
                        val isInflatedModelDrain = source == LineSource.MODEL && unitCost >= 100.0 &&
                            (dLower.contains("drain assembly") || dLower.contains("drain kit") || dLower.contains("shower drain") || dLower.contains("drain relocation") || dLower.contains("pvc drain"))
                        if (isInflatedModelDrain) {
                            resolvedDisplayDesc = "2 in. PVC DWV Drain Pipe and Fittings Assortment"
                            unitCost = 49.20
                            effectiveUnit = "lot"
                            effectiveQty = 1.0
                        }
                    }

                    val isUnpriceableZero = !isClientSupplied && calcLine.needsMeasurement && unitCost <= 0.0
                    val calcQty = if (effectiveQty > 0.0) effectiveQty else 1.0
                    val total = if (isExcludedLine || isUnpriceableZero || isClientSupplied) {
                        0.0
                    } else {
                        Money.round(calcQty * unitCost * (1.0 + calcLine.wastePct))
                    }

                    // Strict protection: brad nails never belong in Paint
                    if ((phase.id == Phases.PAINT || phase.id.contains("paint")) &&
                        calcLine.description.contains("brad nail", ignoreCase = true)
                    ) {
                        continue
                    }

                    val isUnknownZeroPrice = !isClientSupplied && !isExcludedLine && unitCost <= 0.0
                    val rawFinalDesc = if (isUnknownZeroPrice && !resolvedDisplayDesc.contains("price needed", ignoreCase = true)) {
                        "$resolvedDisplayDesc - Price needed"
                    } else {
                        resolvedDisplayDesc
                    }
                    val finalDesc = LineNamer.clean(rawFinalDesc)
                    val finalConfidence = when {
                        isClientSupplied -> 0.95
                        isUnpriceableZero -> 0.20
                        isUnknownZeroPrice -> 0.20
                        sanityWarning != null -> 0.25
                        source == LineSource.COST_BOOK -> 0.90
                        priceUnverified -> 0.35
                        else -> calcLine.confidence
                    }

                    lines.add(
                        EstimateLineEntity(
                            id = UUID.randomUUID().toString(),
                            estimateId = estimateId,
                            phase = if (calcLine.phase.isNotBlank() && calcLine.phase == Phases.FINISH_CARPENTRY && phase.id.startsWith("demo")) Phases.FINISH_CARPENTRY else phase.id,
                            trade = calcLine.trade.ifBlank { trade },
                            description = finalDesc,
                            qty = calcQty,
                            unit = effectiveUnit,
                            materialUnitCost = unitCost,
                            laborUnitCost = 0.0,
                            wastePct = calcLine.wastePct,
                            materialTotal = total,
                            laborTotal = 0.0,
                            source = source,
                            confidence = finalConfidence,
                            sortOrder = sortOrder++,
                            owned = isOwnedLine,
                            excludeFromTotal = isExcludedLine,
                            needsMeasurement = isUnpriceableZero,
                            priceUnverified = if (isClientSupplied) false else (priceUnverified || calcLine.needsMeasurement)
                        )
                    )
                }
            }
        }

        // 2.4. Inject validated JSON takeoff lines (when model returned structured JSON takeoff)
        if (validatedJsonTakeoff != null && validatedJsonTakeoff.lines.isNotEmpty()) {
            for (vLine in validatedJsonTakeoff.lines) {
                val alreadyCovered = lines.any { existing ->
                    existing.phase.equals(vLine.phase, ignoreCase = true) &&
                        !existing.unit.equals("HRS", ignoreCase = true) &&
                        (existing.description.equals(vLine.description, ignoreCase = true) ||
                            (exteriorWallResult.lines.isNotEmpty() && existing.source == LineSource.CALCULATOR &&
                                (vLine.description.contains("stud", ignoreCase = true) || vLine.description.contains("osb", ignoreCase = true) || vLine.description.contains("plate", ignoreCase = true))))
                }
                if (!alreadyCovered) {
                    lines.add(vLine.copy(sortOrder = sortOrder++))
                }
            }
        }

        // 2.5. Enforce per-category reuse suppression, cross-phase dedupe, reconciliation, and per-phase ordering
        val reuseFilteredLines = lines.filterNot { line ->
            !line.unit.equals("HRS", ignoreCase = true) && reuseContext.isSuppressedByReuse(line.description, line.phase)
        }
        val dedupedLines = dedupeIncidentalsAcrossPhases(reuseFilteredLines)
        val preReconcileOrdered = orderPhaseLines(dedupedLines, activePhases.map { it.id })
        val reconciled = TakeoffReconciler.reconcile(scope, preReconcileOrdered, scope.brief, answerEffects)
        val finalOrderedLines = orderPhaseLines(reconciled.lines, activePhases.map { it.id })

        // 3. Fees: Markup + Supplies & Consumables (when LLM takeoff dropped consumables NOT covered deterministically) + Permit + Contingency + Tax
        val hasItemizedIncidentals = finalOrderedLines.any { line ->
            line.materialUnitCost > 0.0 && (
                LineNamer.canonicalIncidentalKey(line.description) != null ||
                line.description.contains("nail", ignoreCase = true) ||
                line.description.contains("screw", ignoreCase = true) ||
                line.description.contains("caulk", ignoreCase = true) ||
                line.description.contains("tape", ignoreCase = true) ||
                line.description.contains("mud", ignoreCase = true) ||
                line.description.contains("adhesive", ignoreCase = true)
            )
        }
        val includeSuppliesFee = llmTakeoffResult.droppedConsumableCount > 0 && !isLaborOnly && !hasItemizedIncidentals
        val extraWarnings = buildList {
            addAll(deckTakeoffResult.warnings)
            addAll(exteriorWallResult.warnings)
            if (!llmTakeoffResult.succeeded) addAll(jsonTakeoffResult.warnings)
            validatedJsonTakeoff?.warnings?.let { addAll(it) }
            addAll(reconciled.warnings)
        }.distinct()
        val (warnings, gaps) = reconcileWarningsAndGaps(
            activePhases = activePhases,
            lines = finalOrderedLines,
            llmTakeoffResult = llmTakeoffResult,
            session = session,
            brief = scope.brief,
            answerEffects = answerEffects,
            supplyContext = supplyContext,
            extraWarnings = extraWarnings
        )
        return BreakdownResult(
            lines = finalOrderedLines,
            fees = buildFees(estimateId, answerEffects, includeSuppliesFee),
            warnings = warnings.distinct(),
            gaps = (gaps + reconciled.gaps).distinct()
        )
    }

    internal fun reconcileWarningsAndGaps(
        activePhases: List<WorkflowPhase>,
        lines: List<EstimateLineEntity>,
        llmTakeoffResult: LlmTakeoffEngine.TakeoffResult,
        session: LlmSession?,
        brief: String = "",
        answerEffects: AnswerEffects = AnswerEffects(),
        supplyContext: SupplyContext = SupplyContext.NONE,
        extraWarnings: List<String> = emptyList()
    ): Pair<List<String>, List<String>> {
        val warnings = mutableListOf<String>()
        val gaps = mutableListOf<String>()
        warnings.addAll(extraWarnings)

        if (session != null && !llmTakeoffResult.succeeded) {
            warnings.add("LLM takeoff unavailable or unparseable — used deterministic fallback.")
        }

        val allMaterialLines = lines.filter { it.laborTotal == 0.0 && !it.unit.equals("HRS", ignoreCase = true) }

        // 1. Per-task material coverage check
        for (phase in activePhases) {
            val phaseMatLines = allMaterialLines.filter { it.phase.equals(phase.id, ignoreCase = true) }
            for (item in phase.items.filter { it.isIncluded }) {
                if (ScopeCostCalculator.isMaterialRequired(item, phase.id)) {
                    val taskKeywords = item.description.lowercase().split(" ")
                        .map { it.trim(',', '.', ';', ':') }
                        .filter { it.length > 3 && it !in setOf("install", "apply", "frame", "sheath", "replace", "build", "hang", "mount", "fit", "put", "place") }

                    val hasTaskCoverage = phaseMatLines.any { matLine ->
                        val matLower = matLine.description.lowercase()
                        matLower.contains(item.description.lowercase()) ||
                        item.description.lowercase().contains(matLower) ||
                        taskKeywords.any { kw -> matLower.contains(kw) }
                    }
                    if (!hasTaskCoverage) {
                        gaps.add("Task '${item.description}' in ${Phases.display(phase.id)} has no corresponding material line.")
                    }
                }
            }
        }

        // 2. Orphan material check (materials with no matching approved task in that phase)
        for (matLine in allMaterialLines) {
            val phase = activePhases.firstOrNull { it.id.equals(matLine.phase, ignoreCase = true) }
            if (phase == null) {
                warnings.add("Orphan material line '${matLine.description}' in phase '${matLine.phase}' has no active phase.")
            } else {
                val matKeywords = matLine.description.lowercase().split(" ")
                    .map { it.trim(',', '.', ';', ':') }
                    .filter { it.length > 3 && it !in setOf("client", "supplied", "price", "needed", "materials", "supplies") }

                val matchesTask = phase.items.filter { it.isIncluded }.any { item ->
                    val itemLower = item.description.lowercase()
                    val matLower = matLine.description.lowercase()
                    matLower.contains(itemLower) ||
                    itemLower.contains(matLower) ||
                    matKeywords.any { kw -> itemLower.contains(kw) } ||
                    TradeRelations.findIncidentalItems(item.description, phase.id, item.qty, item.unit).any { inc ->
                        inc.description.lowercase().contains(matLower) ||
                        matLower.contains(inc.description.lowercase())
                    }
                }
                if (!matchesTask && matLine.source == LineSource.MODEL) {
                    warnings.add("Orphan material line '${matLine.description}' in ${Phases.display(matLine.phase)} has no corresponding approved task.")
                }
            }
        }

        // 3. Unverified / needs measurement / allowance lines + installed-rate price sanity warnings
        val unverifiedLines = lines.filter { (it.priceUnverified || it.needsMeasurement) && !it.owned && !it.excludeFromTotal }
        if (unverifiedLines.isNotEmpty()) {
            warnings.add("${unverifiedLines.size} line item(s) have unverified pricing or require confirmed measurements.")
        }
        for (line in allMaterialLines) {
            if (line.source != LineSource.COST_BOOK && !line.owned && !line.excludeFromTotal) {
                val sanity = PriceSanity.installedRateWarning(line.description, line.unit, line.materialUnitCost)
                if (sanity != null) warnings.add(sanity)
            }
        }

        // 4. Round Seven Fix 2: Scope/pricing contradiction checks
        val noNewJoists = ScopeGapAnalyzer.hasNoNewJoistsConstraint(brief, answerEffects)
        if (noNewJoists) {
            val badJoistMat = allMaterialLines.any {
                val d = it.description.lowercase()
                d.contains("joist") && !d.contains("hanger") && it.materialTotal > 0.0
            }
            if (badJoistMat) {
                warnings.add("Contradiction: scope/answers state no new joists, but a new joist material line is priced.")
            }
        }
        if (supplyContext.supplies(SupplyContext.Category.DECKING_RAILING)) {
            val pricedDecking = allMaterialLines.filter {
                SupplyContext.categoryOfText(it.description) == SupplyContext.Category.DECKING_RAILING && it.materialTotal > 0.0
            }
            if (pricedDecking.isNotEmpty()) {
                warnings.add("Contradiction: customer supplies decking/railings, but ${pricedDecking.first().description} is priced > $0.")
            }
        }
        val combinedText = "$brief ${answerEffects.notes.joinToString(" ")}".lowercase()
        val hangersStated = combinedText.contains("joist hanger") || combinedText.contains("hangers to each end") ||
            answerEffects.flags["deck_joist_hangers"] == true
        if (hangersStated && allMaterialLines.none { it.description.contains("joist hanger", ignoreCase = true) }) {
            warnings.add("Contradiction: joist hangers were stated in brief/answers, but no joist hanger material line was generated.")
        }

        return Pair(warnings.distinct(), gaps.distinct())
    }

    /** Flags any non-client-supplied, non-owned $0 material line so it surfaces as "Price needed" instead of silently $0. */
    fun flagUnknownZeroPriceLine(line: EstimateLineEntity): EstimateLineEntity {
        val isLabor = line.unit.equals("HRS", ignoreCase = true) || (line.laborTotal > 0.0 && line.materialTotal == 0.0)
        val isClientSupplied = LineNamer.isCustomerSupplied(line.description)
        if (isLabor || isClientSupplied || line.owned || line.excludeFromTotal || line.materialUnitCost > 0.0) {
            return line
        }
        val flaggedDesc = if (line.description.contains("price needed", ignoreCase = true)) {
            line.description
        } else {
            "${line.description} - Price needed"
        }
        return line.copy(description = flaggedDesc, confidence = 0.20)
    }

    private fun buildFees(
        estimateId: String,
        answerEffects: AnswerEffects,
        includeSuppliesFee: Boolean = false
    ): List<EstimateFeeEntity> {
        // Only charge permit fee if explicitly confirmed required (never on unsure/unknown).
        val permitFlat = if (answerEffects.flags["permit"] == true) 425.0 else 0.0
        // Round Six: default 15% markup on materials only; explicit 0.0 in takeoff honors 0%.
        val markupRate = if (TakeoffKeys.MARKUP_PCT in answerEffects.takeoff) {
            (answerEffects.takeoff[TakeoffKeys.MARKUP_PCT] ?: 0.0).coerceAtLeast(0.0)
        } else {
            com.dmgallery.campfire.estimator.pdf.ContractorProfile.DEFAULT_MARKUP_PCT
        }
        val taxRate = answerEffects.takeoff[TakeoffKeys.TAX_PCT]?.takeIf { it > 0.0 } ?: 0.0
        val contingencyRate = answerEffects.takeoff[TakeoffKeys.CONTINGENCY_PCT]?.takeIf { it > 0.0 }
            ?: answerEffects.flags.entries
                .firstOrNull { (k, v) -> v && k.startsWith("contingency_pct_") }
                ?.key?.removePrefix("contingency_pct_")?.toDoubleOrNull()?.let { it / 100.0 }
            ?: 0.0

        val fees = mutableListOf(
            EstimateFeeEntity(
                id = UUID.randomUUID().toString(),
                estimateId = estimateId,
                kind = FeeKinds.MARKUP,
                label = "Markup",
                ratePct = markupRate,
                appliesTo = "materials",
                hiddenFromCustomer = true,
                sortOrder = 10
            )
        )

        if (includeSuppliesFee) {
            fees.add(
                EstimateFeeEntity(
                    id = UUID.randomUUID().toString(),
                    estimateId = estimateId,
                    kind = FeeKinds.OTHER,
                    label = "Supplies & Consumables",
                    ratePct = LlmTakeoffEngine.DEFAULT_SUPPLIES_PCT,
                    flatAmount = 0.0,
                    appliesTo = "materials",
                    hiddenFromCustomer = false,
                    sortOrder = 15
                )
            )
        }

        fees.add(
            EstimateFeeEntity(
                id = UUID.randomUUID().toString(),
                estimateId = estimateId,
                kind = FeeKinds.PERMIT,
                label = "Permits & Inspections Allowance",
                flatAmount = permitFlat,
                ratePct = 0.0,
                appliesTo = "subtotal",
                hiddenFromCustomer = false,
                sortOrder = 20
            )
        )

        if (contingencyRate > 0.0) {
            fees.add(
                EstimateFeeEntity(
                    id = UUID.randomUUID().toString(),
                    estimateId = estimateId,
                    kind = FeeKinds.CONTINGENCY,
                    label = "Contingency (${(contingencyRate * 100).toInt()}%)",
                    ratePct = contingencyRate,
                    flatAmount = 0.0,
                    appliesTo = "subtotal",
                    hiddenFromCustomer = false,
                    sortOrder = 25
                )
            )
        }

        fees.add(
            EstimateFeeEntity(
                id = UUID.randomUUID().toString(),
                estimateId = estimateId,
                kind = FeeKinds.TAX,
                label = "Sales Tax",
                ratePct = taxRate,
                flatAmount = 0.0,
                appliesTo = "materials",
                hiddenFromCustomer = false,
                sortOrder = 30
            )
        )
        return fees
    }

    /**
     * Determines relative labor weights for active phases based on trade intensity.
     */
    private fun computePhaseLaborWeights(phases: List<WorkflowPhase>): Map<String, Double> {
        val rawWeights = mutableMapOf<String, Double>()
        for (phase in phases) {
            val w = when (phase.id) {
                Phases.DEMO -> 1.0
                Phases.SITEPREP -> 0.5
                Phases.FOUNDATION -> 1.5
                Phases.FRAMING -> 1.8
                Phases.ROOFING -> 1.5
                Phases.SIDING -> 1.3
                Phases.WINDOWS_DOORS -> 1.0
                Phases.ELECTRICAL -> 1.5
                Phases.PLUMBING -> 1.6
                Phases.HVAC -> 1.4
                Phases.INSULATION -> 0.8
                Phases.DRYWALL -> 1.5
                Phases.FINISH_CARPENTRY -> 1.3
                Phases.FLOORING -> 1.2
                Phases.PAINT -> 1.2
                Phases.FIXTURES -> 1.0
                Phases.CLEANUP -> 0.5
                else -> 1.0
            }
            // Scale slightly by item count in phase
            val taskBonus = phase.items.count { it.isIncluded } * 0.15
            rawWeights[phase.id] = w + taskBonus
        }

        val totalWeight = rawWeights.values.sum().coerceAtLeast(0.1)
        return rawWeights.mapValues { (_, v) -> v / totalWeight }
    }

    private fun consolidatePhaseMaterialLines(rawLines: List<CalcLine>, phaseId: String): List<CalcLine> {
        val grouped = mutableMapOf<String, CalcLine>()

        for (line in rawLines) {
            val cleanDesc = LineNamer.clean(line.description)
            val lk = if (line.source == LineSource.MODEL) null else LineNamer.parseLumberKey(cleanDesc)
            val incKey = if (lk == null) LineNamer.canonicalIncidentalKey(cleanDesc) else null

            val key = when {
                lk != null -> lk.mergeKey
                incKey != null -> incKey
                else -> primaryMaterialCategoryKey(cleanDesc, phaseId)
            }

            val existing = grouped[key]
            if (existing == null) {
                val canonicalDesc = if (lk != null) lk.canonicalName else cleanDesc
                grouped[key] = line.copy(description = canonicalDesc)
            } else {
                if (lk != null) {
                    // Exact same lumber dimension & length: lump together by summing quantities
                    grouped[key] = existing.copy(
                        qty = existing.qty + line.qty,
                        description = lk.canonicalName
                    )
                } else if (incKey != null) {
                    // A packaged (formula) line owns the incidental; an unpackaged duplicate of it never stacks on top.
                    if (existing.packageKind != null && line.packageKind == null) continue
                    if (existing.packageKind == null && line.packageKind != null) {
                        grouped[key] = line.copy(description = cleanDesc)
                        continue
                    }
                    // Deterministic DeckTakeoff joist hangers override generic per-task joist hanger incidentals (no stacking)
                    if (incKey == "incidental_joist_hangers") {
                        if (line.source == LineSource.CALCULATOR && existing.source != LineSource.CALCULATOR) {
                            grouped[key] = line.copy(description = cleanDesc)
                            continue
                        }
                        if (existing.source == LineSource.CALCULATOR && line.source != LineSource.CALCULATOR) {
                            continue
                        }
                    }
                    // Same canonical incidental: sum only when both come from distinct measured dimensional scope;
                    // otherwise take max so unmeasured / 1-lot sub-steps don't stack duplicate buckets or boxes.
                    val mergedQty = if (existing.fromMeasuredScope && line.fromMeasuredScope) {
                        Money.round(existing.qty + line.qty)
                    } else {
                        maxOf(existing.qty, line.qty)
                    }
                    grouped[key] = existing.copy(
                        qty = mergedQty,
                        owned = existing.owned && line.owned,
                        excludeFromTotal = existing.excludeFromTotal && line.excludeFromTotal,
                        needsMeasurement = existing.needsMeasurement || line.needsMeasurement,
                        fromMeasuredScope = existing.fromMeasuredScope || line.fromMeasuredScope
                    )
                } else if (key == "plumbing_shower_drain") {
                    // Never stack multiple $150 drain-assembly model estimates; prefer deterministic/CostBook material-only line
                    val existingIsModel = existing.source == LineSource.MODEL
                    val lineIsModel = line.source == LineSource.MODEL
                    if (existingIsModel && !lineIsModel) {
                        grouped[key] = line.copy(description = cleanDesc)
                    } else if (!existingIsModel && lineIsModel) {
                        // keep existing deterministic/CostBook line
                    } else if (line.materialUnitCost in 1.0..existing.materialUnitCost) {
                        grouped[key] = line.copy(description = cleanDesc)
                    }
                } else if (isPrimaryBulkMaterialKey(key)) {
                    if (line.confidence > existing.confidence || line.qty > existing.qty) {
                        grouped[key] = line.copy(description = cleanDesc)
                    }
                } else {
                    if (cleanDesc.equals(existing.description, ignoreCase = true) &&
                        CostBookMatcher.canonicalUnit(existing.unit) == CostBookMatcher.canonicalUnit(line.unit)
                    ) {
                        // Same material & compatible unit: sum quantities
                        grouped[key] = existing.copy(
                            qty = Money.round(existing.qty + line.qty),
                            description = cleanDesc,
                            needsMeasurement = existing.needsMeasurement || line.needsMeasurement
                        )
                    } else {
                        grouped["${key}_${cleanDesc.hashCode()}"] = line.copy(description = cleanDesc)
                    }
                }
            }
        }
        return grouped.values.toList()
    }

    fun isFlooringMaterialLine(description: String): Boolean {
        val d = description.lowercase()
        return d.contains("flooring underlayment") ||
            (d.contains("underlayment") && d.contains("vapor barrier")) ||
            d.contains("transition molding") ||
            d.contains("transition t-molding") ||
            d.contains("transition strip") ||
            d.contains("flooring carton") ||
            d.contains("vinyl plank") ||
            d.contains("lvp") ||
            d.contains("laminate floor") ||
            d.contains("hardwood floor") ||
            d.contains("feather-finish floor patch") ||
            d.contains("self-leveling floor")
    }

    private fun preferredPhaseForIncidental(incKey: String): String? = when (incKey) {
        "incidental_joint_compound", "incidental_joint_tape", "incidental_sanding",
        "incidental_drywall_screws", "incidental_corner_bead" -> Phases.DRYWALL
        "incidental_framing_nails", "incidental_sheathing_nails", "incidental_joist_hangers",
        "incidental_hanger_nails", "incidental_hurricane_ties" -> Phases.FRAMING
        "incidental_painters_tape", "incidental_paint_rollers", "incidental_paint_brushes",
        "incidental_primer", "incidental_painters_caulk" -> Phases.PAINT
        "incidental_pvc_cement", "incidental_thread_seal", "incidental_plumbers_putty" -> Phases.PLUMBING
        else -> null
    }

    /**
     * Deduplicates shared consumables/incidentals across phases (e.g. joint compound or 16d nails
     * triggered in both Rough-In and Drywall) so a single job does not bill the same bucket/box twice.
     */
    private fun dedupeIncidentalsAcrossPhases(lines: List<EstimateLineEntity>): List<EstimateLineEntity> {
        val result = lines.toMutableList()
        val seenIndexByKey = mutableMapOf<String, Int>()
        val indicesToRemove = mutableSetOf<Int>()

        for (i in result.indices) {
            val line = result[i]
            val isLabor = line.unit.equals("HRS", ignoreCase = true) || (line.laborTotal > 0.0 && line.materialTotal == 0.0)
            if (isLabor) continue
            val incKey = LineNamer.canonicalIncidentalKey(line.description) ?: continue
            val prevIdx = seenIndexByKey[incKey]
            if (prevIdx == null) {
                seenIndexByKey[incKey] = i
            } else {
                val prev = result[prevIdx]
                if (prev.phase.equals(line.phase, ignoreCase = true)) continue
                val prefPhase = preferredPhaseForIncidental(incKey)
                val keepCurrent = prefPhase != null &&
                    line.phase.lowercase().contains(prefPhase) &&
                    !prev.phase.lowercase().contains(prefPhase)
                val mergedQty = maxOf(prev.qty, line.qty)
                if (keepCurrent) {
                    val updatedTotal = if (line.owned || line.excludeFromTotal) 0.0 else Money.round(mergedQty * line.materialUnitCost * (1.0 + line.wastePct))
                    result[i] = line.copy(qty = mergedQty, materialTotal = updatedTotal)
                    indicesToRemove.add(prevIdx)
                    seenIndexByKey[incKey] = i
                } else {
                    val updatedTotal = if (prev.owned || prev.excludeFromTotal) 0.0 else Money.round(mergedQty * prev.materialUnitCost * (1.0 + prev.wastePct))
                    result[prevIdx] = prev.copy(qty = mergedQty, materialTotal = updatedTotal)
                    indicesToRemove.add(i)
                }
            }
        }
        return result.filterIndexed { idx, _ -> idx !in indicesToRemove }
    }

    /**
     * Orders lines within each phase: Labour first, then Materials by total price high to low.
     */
    private fun orderPhaseLines(lines: List<EstimateLineEntity>, phaseOrder: List<String>): List<EstimateLineEntity> {
        val orderIndex = phaseOrder.withIndex().associate { it.value to it.index }
        val sorted = lines.sortedWith(
            compareBy<EstimateLineEntity> { orderIndex[it.phase] ?: Phases.index(it.phase) }
                .thenBy { line ->
                    val isLabor = line.unit.equals("HRS", ignoreCase = true) || (line.laborTotal > 0.0 && line.materialTotal == 0.0)
                    if (isLabor) 0 else 1
                }
                .thenByDescending { it.materialTotal }
                .thenBy { it.description.lowercase() }
        )
        return sorted.mapIndexed { idx, line -> line.copy(sortOrder = idx) }
    }

    fun isProtectionMaterialLine(description: String): Boolean {
        val d = description.lowercase()
        val key = LineNamer.canonicalIncidentalKey(d)
        if (key == "incidental_drop_cloth") return true
        return d.contains("drop cloth") ||
            d.contains("drop cloths") ||
            d.contains("canvas drop") ||
            d.contains("tarp") ||
            d.contains("tarps") ||
            (d.contains("plastic") && d.contains("sheeting") && (d.contains("drop") || d.contains("tarp") || d.contains("masking")))
    }

    private fun primaryMaterialCategoryKey(description: String, phaseId: String): String {
        val d = description.lowercase()
        val p = phaseId.lowercase()

        return when {
            p.contains("floor") && (d.contains("lvp") || d.contains("vinyl plank") || d.contains("laminate") || d.contains("hardwood") || d.contains("flooring carton") || d.contains("tile and thinset") || d.contains("carpet")) && !d.contains("underlayment") && !d.contains("transition") && !d.contains("threshold") -> "primary_flooring_bulk"
            p.contains("drywall") && (d.contains("drywall panel") || d.contains("sheetrock") || d.contains("backer board") || d.contains("cement board") || d.contains("greenboard") || d.contains("5/8") || d.contains("1/2")) -> "primary_drywall_bulk"
            p.contains("paint") && (d.contains("wall paint") || d.contains("latex") || d.contains("finish coat") || d.contains("primer") || d.contains("stain")) -> "primary_paint_bulk"
            p.contains("roof") && (d.contains("shingle") || d.contains("roofing") || d.contains("underlayment paper")) -> "primary_roofing_bulk"
            p.contains("siding") && (d.contains("siding") || d.contains("clapboard") || d.contains("hardie") || d.contains("vinyl siding")) &&
                !d.contains("fastener") && !d.contains("nail") && !d.contains("screw") && !d.contains("staple") && !d.contains("caulk") -> "primary_siding_bulk"
            (d.contains("sheathing") || d.contains("osb") || d.contains("plywood")) && !d.contains("nail") && !d.contains("screw") && !d.contains("fastener") && !d.contains("staple") -> "primary_sheathing_bulk"
            d.contains("bottom plate") || d.contains("sill plate") -> "framing_bottom_plate"
            d.contains("top plate") -> "framing_top_plate"
            d.contains("stringer") -> "framing_stair_stringer"
            d.contains("tread") -> "framing_stair_tread"
            d.contains("timber post") || d.contains("support post") || d.contains("ground contact") -> "framing_support_post"
            Regex("""\brim\b""").containsMatchIn(d) && !d.contains("hanger") -> "framing_rim_lumber"
            d.contains("104-5/8") || d.contains("92-5/8") || d.contains("framing stud") -> "framing_wall_studs"
            (d.contains("drain assembly") || d.contains("drain kit") || d.contains("shower drain") || d.contains("drain relocation") || d.contains("pvc dwv") || d.contains("p-trap")) && !d.contains("cement") && !d.contains("primer") -> "plumbing_shower_drain"
            (p.contains("framing") || p.contains("carpentry") || d.contains("framing") || d.contains("lumber")) &&
                (d.contains("stud") || d.contains("joist") || d.contains("rafter") || d.contains("beam") || d.contains("post") || d.contains("ledger") || Regex("""\b[1246]x[24681012]+\b""").containsMatchIn(d)) &&
                !d.contains("nail") && !d.contains("screw") && !d.contains("fastener") && !d.contains("anchor") && !d.contains("adhesive") && !d.contains("glue") -> "primary_framing_bulk"
            true &&
                (d.contains("shower") || d.contains("enclosure") || d.contains("pan") || d.contains("stall") || d.contains("surround") || d.contains("tub") || d.contains("vanity") || d.contains("toilet") || d.contains("sink") || d.contains("faucet")) &&
                !d.contains("valve") && !d.contains("p-trap") && !d.contains("fitting") && !d.contains("drain") &&
                !ScopeCostCalculator.isHardwareOrAccessoryOnlyTask(d) -> "primary_fixtures_bulk"
            else -> d.replace(Regex("""[^a-z0-9]"""), "_").trim('_')
        }
    }

    private fun isPrimaryBulkMaterialKey(key: String): Boolean {
        return key.startsWith("primary_") && key.endsWith("_bulk")
    }

    /**
     * LLM-First Cost & Material Breakdown:
     * The LLM parses the actual job brief, clarified answers, and approved Scope of Work FIRST,
     * deciding realistic labor hours, which phases actually need materials (or NO_MATERIALS),
     * and which TradeFormulas calculators / TradeRelations edge graphs genuinely apply.
     * Prices are then resolved against the contractor's CostBookDao.
     */
    private suspend fun breakdownWithLlm(
        estimateId: String,
        scope: ScopeWorkflow,
        costBookDao: CostBookDao,
        session: LlmSession,
        answerEffects: AnswerEffects,
        durationDays: Double?
    ): BreakdownResult {
        val activePhases = scope.phases.filter { it.isIncluded }.sortedBy { it.order }
        val excludedPhases = scope.phases.filter { !it.isIncluded }
        val excludedTaskDescriptions = scope.phases.flatMap { p ->
            if (!p.isIncluded) {
                listOf(p.name) + p.items.map { it.description }
            } else {
                p.items.filter { !it.isIncluded }.map { it.description }
            }
        } + scope.removedItems
        val isMaterialOnly = answerEffects.flags["material_only"] == true
        val isLaborOnly = answerEffects.flags["labor_only"] == true

        val systemPrompt = """
            You are a senior general contractor and maintenance estimator.
            Parse the user's job description, clarified details, and approved Scope of Work FIRST, then output ONLY the labor hours, materials, and trade calculators that genuinely apply to THIS specific job.

            CRITICAL RULES:
            1. STRICT SCOPE ADHERENCE: Output labor and materials ONLY for phases and tasks listed under APPROVED SCOPE OF WORK. NEVER output materials for anything listed under EXCLUDED FROM SCOPE or removed by the user (e.g., if trim, corner trim, jambs, fascia, or soffit were removed, do NOT output them).
            2. Never invent materials, wood boards, trash bags, or dump fees that are not genuinely needed for this job.
            3. OWNER/CLIENT-SUPPLIED MATERIALS: If the brief states the owner/client supplies a material (e.g., owner supplies siding, contractor supplies fasteners), either set client_supplied=true (cost 0) for the owner-supplied material or omit it, and price ONLY the contractor-supplied materials (e.g., siding nails/fasteners) in realistic quantities for the job area.
            4. REALISTIC EXTERIOR SIDING SIZING & LABOR: For siding a building given footprint dimensions (L x W), compute perimeter = 2*(L+W), multiply by wall height (typically 9 ft per story, plus gables for pitched roofs, minus ~10-15% for openings) to get net siding sq ft (1 square = 100 sq ft). Typical single-man installation labor is ~4-6 hours per square for vinyl siding and ~6-8 hours per square for fiber cement/wood siding.
            5. If debris or grass clippings are dumped/left on site, do NOT output dump fees, disposal fees, or trash bags.
            6. If a phase is pure labor (such as mowing a lawn, trimming bushes, raking/blowing clippings on site, inspection, or maintenance using existing tools), output:
               NO_MATERIALS: <phase_id>
            7. Strictly respect any user-stated project duration (for example: half day = 4.0 hours, 1 day = 8.0 hours, 2 days = 16.0 hours).
            8. Only emit CALCULATE when an actual construction dimensional formula applies (framing_wall, drywall, painting, flooring).
            9. INCIDENTALS DOMAIN: Only set incidentals_domain on a MATERIAL line to a construction trade (framing, drywall, paint, flooring, plumbing, electrical, finish_carpentry) when that trade's fasteners/consumables are genuinely needed for that item; otherwise set it to none. Use finish_carpentry ONLY for INTERIOR wood baseboards, moldings, or casings — NEVER for exterior siding, corner trim, J-channel, fascia, or soffit (use none for those).
            10. Output plain text lines only (no markdown bold, no code fences, no prose).

            OUTPUT FORMAT:
            DURATION_HOURS: <total single-man labor hours for the whole job>
            PHASE_HOURS: <phase_id> | <hours for this phase>
            CALCULATE: <phase_id> | <framing_wall|drywall|painting|flooring> | <qty> | <unit>
            MATERIAL: <phase_id> | <specific item description> | <qty> | <unit> | <est_unit_cost_usd> | <client_supplied: true|false> | <incidentals_domain: framing|drywall|paint|flooring|plumbing|electrical|finish_carpentry|none>
            NO_MATERIALS: <phase_id>
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("PROJECT NAME: ${scope.projectName}")
            appendLine("BRIEF: ${scope.brief}")
            if (durationDays != null && durationDays > 0.0) {
                appendLine("USER-SPECIFIED DURATION: $durationDays days (${Money.round(durationDays * 8.0)} total single-man hours — MUST be honored)")
            }
            if (answerEffects.notes.isNotEmpty()) {
                appendLine("CLARIFIED DETAILS:")
                answerEffects.notes.forEach { appendLine("  - $it") }
            }
            if (answerEffects.flags.isNotEmpty()) {
                appendLine("FLAGS:")
                answerEffects.flags.forEach { (k, v) -> appendLine("  $k = $v") }
            }
            appendLine()
            appendLine("APPROVED SCOPE OF WORK:")
            for (phase in activePhases) {
                appendLine("PHASE: ${phase.id} | ${phase.name}")
                for (item in phase.items.filter { it.isIncluded }) {
                    appendLine("  - ${item.description} [Trade: ${item.trade}] [Qty: ${item.qty}] [Unit: ${item.unit}]")
                }
            }
            if (excludedTaskDescriptions.isNotEmpty()) {
                appendLine()
                appendLine("EXCLUDED FROM SCOPE (USER REMOVED — DO NOT INCLUDE OR PRICE ANY OF THESE):")
                excludedTaskDescriptions.distinct().forEach { appendLine("  - $it") }
            }
        }

        val raw = session.generate(
            system = systemPrompt,
            user = userPrompt,
            maxTokens = 1400,
            temperature = 0.15,
            thinking = false
        )

        var llmDurationHours: Double? = null
        val llmPhaseHours = mutableMapOf<String, Double>()
        val phaseCalcMap = mutableMapOf<String, MutableList<CalcLine>>()
        val validPhaseIds = activePhases.map { it.id }.toSet()
        val excludedPhaseIds = excludedPhases.map { it.id.lowercase() }.toSet()
        val excludedPhaseNames = excludedPhases.map { it.name.lowercase() }.toSet()

        // Build deterministic excluded-concept filter for concepts the user removed and that do NOT appear in active tasks
        val activeScopeText = activePhases.joinToString(" ") { p ->
            p.name + " " + p.items.filter { it.isIncluded }.joinToString(" ") { it.description }
        }.lowercase()
        val excludedText = excludedTaskDescriptions.joinToString(" ").lowercase()
        val trackedConcepts = listOf(
            "trim", "corner trim", "jamb", "j-channel", "j channel", "fascia", "soffit",
            "housewrap", "tyvek", "flashing", "gutter", "baseboard", "molding", "casing",
            "underlayment", "transition", "threshold", "paint", "primer", "caulk", "putty", "sanding"
        )
        val strictlyExcludedConcepts = trackedConcepts.filter { concept ->
            val regex = Regex("""\b${Regex.escape(concept)}s?\b""")
            regex.containsMatchIn(excludedText) && !regex.containsMatchIn(activeScopeText)
        }
        val isExteriorSidingProject = activePhases.any {
            it.id.equals(Phases.SIDING, ignoreCase = true) || it.id.contains("siding", ignoreCase = true)
        } || scope.brief.lowercase().contains("siding")

        fun isMaterialExcludedByUser(desc: String): Boolean {
            if (strictlyExcludedConcepts.isEmpty()) return false
            val d = desc.lowercase()
            return strictlyExcludedConcepts.any { concept ->
                Regex("""\b${Regex.escape(concept)}s?\b""").containsMatchIn(d)
            }
        }

        fun resolvePhaseId(rawId: String): String? {
            val cleaned = rawId.trim().lowercase().replace(" ", "_")
            if (cleaned in excludedPhaseIds || rawId.trim().lowercase() in excludedPhaseNames) return null
            if (cleaned in validPhaseIds) return cleaned
            return activePhases.firstOrNull {
                it.id.equals(cleaned, ignoreCase = true) ||
                    it.name.equals(rawId.trim(), ignoreCase = true) ||
                    (cleaned.length >= 3 && (it.id.contains(cleaned, ignoreCase = true) || cleaned.contains(it.id, ignoreCase = true)))
            }?.id
        }

        raw.lines().forEach { rawLine ->
            val tagLine = rawLine.trim()
                .replace(Regex("""^[#*_`\s]+"""), "")
                .replace(Regex("""[*_`]+$"""), "")
                .trim()
            if (tagLine.isBlank()) return@forEach

            when {
                tagLine.startsWith("DURATION_HOURS:", ignoreCase = true) -> {
                    val v = Regex("""\d+(?:\.\d+)?""").find(tagLine.substringAfter(":"))?.value?.toDoubleOrNull()
                    if (v != null && v > 0.0) llmDurationHours = v
                }
                tagLine.startsWith("PHASE_HOURS:", ignoreCase = true) -> {
                    val parts = tagLine.substringAfter(":").split("|").map { it.trim() }
                    if (parts.size >= 2) {
                        val pid = resolvePhaseId(parts[0]) ?: return@forEach
                        val hrs = Regex("""\d+(?:\.\d+)?""").find(parts[1])?.value?.toDoubleOrNull()
                        if (hrs != null && hrs > 0.0) {
                            llmPhaseHours[pid] = hrs
                        }
                    }
                }
                tagLine.startsWith("CALCULATE:", ignoreCase = true) -> {
                    val parts = tagLine.substringAfter(":").split("|").map { it.trim() }
                    if (parts.size >= 3) {
                        val pid = resolvePhaseId(parts[0]) ?: return@forEach
                        val formula = parts[1].lowercase()
                        val qty = Regex("""\d+(?:\.\d+)?""").find(parts[2])?.value?.toDoubleOrNull() ?: 0.0
                        if (qty > 0.0) {
                            val computed = when {
                                formula.contains("framing") -> TradeFormulas.computeFramingWall(qty)
                                formula.contains("drywall") -> TradeFormulas.computeDrywall(qty)
                                formula.contains("paint") -> TradeFormulas.computePainting(qty)
                                formula.contains("floor") -> TradeFormulas.computeFlooring(qty)
                                else -> emptyList()
                            }
                            if (computed.isNotEmpty()) {
                                phaseCalcMap.getOrPut(pid) { mutableListOf() }.addAll(
                                    computed.map { it.copy(phase = pid) }
                                )
                            }
                        }
                    }
                }
                tagLine.startsWith("MATERIAL:", ignoreCase = true) -> {
                    val parts = tagLine.substringAfter(":").split("|").map { it.trim() }
                    if (parts.size >= 5) {
                        val pid = resolvePhaseId(parts[0]) ?: return@forEach
                        val desc = parts[1]
                        if (isMaterialExcludedByUser(desc)) return@forEach
                        val qty = Regex("""\d+(?:\.\d+)?""").find(parts[2])?.value?.toDoubleOrNull() ?: 1.0
                        val unit = parts[3].ifBlank { "ea" }
                        val unitCost = Regex("""\d+(?:\.\d+)?""").find(parts[4])?.value?.toDoubleOrNull() ?: 0.0
                        val clientSupplied = parts.getOrNull(5)?.lowercase() == "true" ||
                            desc.contains("client supplied", ignoreCase = true) ||
                            desc.contains("client-supplied", ignoreCase = true)
                        val rawDomain = parts.getOrNull(6)?.trim()?.lowercase() ?: "none"
                        val domain = if (rawDomain == Phases.FINISH_CARPENTRY && (isExteriorSidingProject || pid.contains("siding") || pid.contains("exterior"))) {
                            "none"
                        } else {
                            rawDomain
                        }

                        if (desc.isNotBlank() && qty > 0.0 && !desc.equals("none", ignoreCase = true)) {
                            val phaseTrade = activePhases.firstOrNull { it.id == pid }
                                ?.items?.firstOrNull { it.isIncluded && it.trade.isNotBlank() }?.trade ?: pid
                            val list = phaseCalcMap.getOrPut(pid) { mutableListOf() }
                            list.add(
                                CalcLine(
                                    phase = pid,
                                    trade = phaseTrade,
                                    description = if (clientSupplied && !desc.contains("client", ignoreCase = true)) "$desc - Client Supplied" else desc,
                                    qty = qty,
                                    unit = unit,
                                    materialUnitCost = if (clientSupplied) 0.0 else unitCost,
                                    laborUnitCost = 0.0,
                                    wastePct = 0.0,
                                    confidence = 0.85,
                                    source = LineSource.MODEL
                                )
                            )
                            if (domain != "none" && domain.isNotBlank()) {
                                val incidentals = TradeRelations.findIncidentalItems(desc, domain, qty, unit, answerEffects)
                                    .filterNot { isMaterialExcludedByUser(it.description) }
                                list.addAll(incidentals.map { it.copy(phase = pid) })
                            }
                        }
                    }
                }
            }
        }

        val lines = mutableListOf<EstimateLineEntity>()
        var sortOrder = 0

        // 1. Labor hours: explicit user duration > LLM DURATION_HOURS > sum(LLM PHASE_HOURS) > bottom-up task hours
        val targetTotalHours: Double? = when {
            durationDays != null && durationDays > 0.0 -> Money.round(durationDays * 8.0)
            llmDurationHours != null && llmDurationHours!! > 0.0 -> Money.round(llmDurationHours!!)
            llmPhaseHours.isNotEmpty() -> Money.round(llmPhaseHours.values.sum())
            else -> null
        }

        val allocatedHours = mutableMapOf<String, Double>()
        if (targetTotalHours != null && activePhases.isNotEmpty()) {
            val llmSum = activePhases.sumOf { llmPhaseHours[it.id] ?: 0.0 }
            val fallbackWeights = computePhaseLaborWeights(activePhases)
            var remainingHours = targetTotalHours
            activePhases.forEachIndexed { index, phase ->
                val weight = if (llmSum > 0.0 && (llmPhaseHours[phase.id] ?: 0.0) > 0.0) {
                    (llmPhaseHours[phase.id] ?: 0.0) / llmSum
                } else {
                    fallbackWeights[phase.id] ?: (1.0 / activePhases.size)
                }
                val hours = if (index == activePhases.size - 1) {
                    Money.round(Math.max(0.5, remainingHours))
                } else {
                    val h = Money.round(targetTotalHours * weight)
                    val capped = h.coerceIn(0.5, Math.max(0.5, remainingHours - 0.5 * (activePhases.size - 1 - index)))
                    remainingHours -= capped
                    Money.round(capped)
                }
                allocatedHours[phase.id] = hours
            }
        } else {
            for (phase in activePhases) {
                val hrs = phase.items.filter { it.isIncluded }.sumOf {
                    ScopeCostCalculator.estimateLaborHours(it, phase.id)
                }
                allocatedHours[phase.id] = if (hrs > 0.0) Money.round(hrs) else 1.0
            }
        }

        // 2. Emit Labor + LLM-parsed Materials (priced against CostBookDao) per active phase
        for (phase in activePhases) {
            val activeItems = phase.items.filter { it.isIncluded }
            if (activeItems.isEmpty()) continue
            val trade = activeItems.firstOrNull { it.trade.isNotBlank() }?.trade ?: phase.id
            val tradeRate = TaskLibrary.rateForTrade(trade, answerEffects)

            if (!isMaterialOnly) {
                val laborHours = Money.round(allocatedHours[phase.id] ?: 1.0).coerceAtLeast(0.5)
                val laborTotal = Money.round(laborHours * tradeRate)
                lines.add(
                    EstimateLineEntity(
                        id = UUID.randomUUID().toString(),
                        estimateId = estimateId,
                        phase = phase.id,
                        trade = trade,
                        description = "Labor",
                        qty = laborHours,
                        unit = "HRS",
                        materialUnitCost = 0.0,
                        laborUnitCost = tradeRate,
                        wastePct = 0.0,
                        materialTotal = 0.0,
                        laborTotal = laborTotal,
                        source = LineSource.MODEL,
                        confidence = 0.90,
                        sortOrder = sortOrder++
                    )
                )
            }

            if (!isLaborOnly) {
                val phaseCalcLines = phaseCalcMap[phase.id].orEmpty()
                val distinctLines = consolidatePhaseMaterialLines(phaseCalcLines, phase.id)
                for (calcLine in distinctLines) {
                    val isPrimaryBulk = isPrimaryBulkMaterialKey(primaryMaterialCategoryKey(calcLine.description, phase.id))
                    val primarySuppliedByClient = answerEffects.flags["client_supplies_materials"] == true ||
                        answerEffects.flags["mixed_material_supply"] == true ||
                        answerEffects.flags["client_supplies_${phase.id.lowercase()}"] == true
                    val isClientSupplied = calcLine.description.contains("client supplied", ignoreCase = true) ||
                        calcLine.description.contains("client-supplied", ignoreCase = true) ||
                        (isPrimaryBulk && primarySuppliedByClient)
                    val displayDesc = LineNamer.clean(calcLine.description)
                    val unitCost = if (isClientSupplied || calcLine.materialUnitCost == 0.0) {
                        0.0
                    } else {
                        ScopeCostCalculator.lookupCostBookPrice(displayDesc, calcLine.unit, costBookDao, calcLine.materialUnitCost)
                            ?: calcLine.materialUnitCost
                    }
                    val source = if (unitCost > 0.0 && ScopeCostCalculator.isCostBookMatch(displayDesc, calcLine.unit, costBookDao, calcLine.materialUnitCost)) {
                        LineSource.COST_BOOK
                    } else {
                        calcLine.source
                    }
                    val total = Money.round(calcLine.qty * unitCost * (1.0 + calcLine.wastePct))
                    lines.add(
                        EstimateLineEntity(
                            id = UUID.randomUUID().toString(),
                            estimateId = estimateId,
                            phase = phase.id,
                            trade = calcLine.trade.ifBlank { trade },
                            description = displayDesc,
                            qty = calcLine.qty,
                            unit = calcLine.unit,
                            materialUnitCost = unitCost,
                            laborUnitCost = 0.0,
                            wastePct = calcLine.wastePct,
                            materialTotal = total,
                            laborTotal = 0.0,
                            source = source,
                            confidence = if (source == LineSource.COST_BOOK) 0.90 else calcLine.confidence,
                            sortOrder = sortOrder++
                        )
                    )
                }
            }
        }

        return BreakdownResult(lines = lines, fees = buildFees(estimateId, answerEffects))
    }
}
