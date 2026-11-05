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
object PhaseBreakdownEngine {

    private const val TAG = "PhaseBreakdownEngine"

    data class BreakdownResult(
        val lines: List<EstimateLineEntity>,
        val fees: List<EstimateFeeEntity>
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
        val lines = mutableListOf<EstimateLineEntity>()
        var sortOrder = 0

        val isMaterialOnly = answerEffects.flags["material_only"] == true
        val isLaborOnly = answerEffects.flags["labor_only"] == true

        val activePhases = scope.phases.filter { it.isIncluded }.sortedBy { it.order }

        // Compute baseline task labor hours per phase
        val phaseTaskHours = activePhases.associate { phase ->
            val hrs = phase.items.filter { it.isIncluded }.sumOf {
                ScopeCostCalculator.estimateLaborHours(it, phase.id)
            }
            phase.id to hrs
        }
        val totalTaskHours = phaseTaskHours.values.sum()

        // 1. Single-Man Labor Allocation
        val allocatedHours = mutableMapOf<String, Double>()
        if (durationDays != null && durationDays > 0.0) {
            val totalLaborHours = Money.round(durationDays * 8.0) // 1-person crew baseline: D days * 8 hours
            val phaseWeights = computePhaseLaborWeights(activePhases)
            var remainingHours = totalLaborHours

            activePhases.forEachIndexed { index, phase ->
                val weight = if (totalTaskHours > 0.0) {
                    (phaseTaskHours[phase.id] ?: 0.0) / totalTaskHours
                } else {
                    phaseWeights[phase.id] ?: (1.0 / activePhases.size)
                }

                val hours = if (index == activePhases.size - 1) {
                    Money.round(Math.max(0.5, remainingHours)) // Ensure all remaining hours are allocated to match total duration
                } else {
                    val h = Money.round(totalLaborHours * weight)
                    val cappedH = h.coerceIn(0.5, Math.max(0.5, remainingHours - 0.5 * (activePhases.size - 1 - index)))
                    remainingHours -= cappedH
                    Money.round(cappedH)
                }
                allocatedHours[phase.id] = hours
            }
        } else {
            // No explicit user duration specified; use bottom-up single-man task labor hours
            for (phase in activePhases) {
                val taskHours = phaseTaskHours[phase.id] ?: 0.0
                allocatedHours[phase.id] = if (taskHours > 0.0) Money.round(taskHours) else 4.0
            }
        }

        // 2. Iterate through each phase
        for (phase in activePhases) {
            val activeItems = phase.items.filter { it.isIncluded }
            if (activeItems.isEmpty()) continue
            val trade = activeItems.firstOrNull { it.trade.isNotBlank() }?.trade ?: phase.id
            val tradeRate = TaskLibrary.rateForTrade(trade, answerEffects)

            // A. Single-Man Labor Line for the entire phase (consolidated into one labor entry per phase)
            if (!isMaterialOnly) {
                val phaseHoursTotal = allocatedHours[phase.id] ?: 4.0
                val laborHours = Money.round(phaseHoursTotal).coerceAtLeast(0.5)
                val laborTotal = Money.round(laborHours * tradeRate)

                val hoursFmt = if (laborHours == laborHours.toLong().toDouble()) "${laborHours.toLong()}" else "$laborHours"
                val tasksSummary = activeItems.joinToString(", ") { it.description }.take(90)
                val laborDesc = if (activeItems.size == 1) {
                    val singleDesc = activeItems[0].description
                    if (singleDesc.lowercase().startsWith("labor")) {
                        "$singleDesc ($hoursFmt hrs single-man crew)"
                    } else {
                        "Labor: $singleDesc ($hoursFmt hrs single-man crew)"
                    }
                } else {
                    "Labor: ${phase.name} ($tasksSummary) ($hoursFmt hrs single-man crew)"
                }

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
                val isBaseboardSalvagedInPhase = (phase.id == Phases.FINISH_CARPENTRY || phase.id == Phases.FLOORING || briefOrPhaseLower.contains("baseboard") || briefOrPhaseLower.contains("trim")) &&
                    (briefOrPhaseLower.contains("reinstall") || briefOrPhaseLower.contains("salvage") || briefOrPhaseLower.contains("reuse") || briefOrPhaseLower.contains("keep existing") || briefOrPhaseLower.contains("repurpose"))

                // Check dimensional calculators & exact relations for each task
                for (item in activeItems) {
                    if (!ScopeCostCalculator.isMaterialRequired(item, phase.id)) {
                        continue
                    }

                    val descLower = item.description.lowercase()
                    val itemIsClientSupplied = descLower.contains("client supplied") ||
                        descLower.contains("supplied by client") ||
                        descLower.contains("client is supplying") ||
                        descLower.contains("client-supplied")

                    // 1. Check exact dimensional formulas (e.g., 100 lnft framing, 400 sqft drywall)
                    val formulaLines = TradeFormulas.matchAndCompute(item.description, phase.id, answerEffects)
                    if (formulaLines != null && formulaLines.isNotEmpty()) {
                        phaseCalcLines.addAll(formulaLines)
                    } else {
                        // 2. Standard resolution from ScopeCostCalculator catalog
                        val (matName, matUnit, matQty, defaultPrice) = ScopeCostCalculator.resolveMaterialRequirement(
                            item = item,
                            phaseId = phase.id,
                            contextBrief = scope.brief,
                            isPhaseSalvaged = isBaseboardSalvagedInPhase
                        )

                        val isPrimaryClientSupplied = itemIsClientSupplied || answerEffects.flags["client_supplies_materials"] == true

                        if (matName.isNotBlank() && matQty > 0.0) {
                            phaseCalcLines.add(
                                CalcLine(
                                    phase = phase.id,
                                    trade = trade,
                                    description = if (isPrimaryClientSupplied) "$matName (client supplied)" else matName,
                                    qty = matQty,
                                    unit = matUnit,
                                    materialUnitCost = if (isPrimaryClientSupplied) 0.0 else defaultPrice,
                                    laborUnitCost = 0.0,
                                    wastePct = if (phase.id in listOf(Phases.PAINT, Phases.DRYWALL, Phases.FRAMING, Phases.FLOORING)) EstimatorDefaults.WASTE_DEFAULT else 0.0,
                                    confidence = 0.80,
                                    source = LineSource.CALCULATOR
                                )
                            )
                        }

                        // 3. Attach incidentals, fasteners, and consumables via TradeRelations
                        val incidentalTrigger = if (matName.isNotBlank()) {
                            matName
                        } else if (descLower.contains("baseboard") || descLower.contains("trim") || descLower.contains("molding")) {
                            "baseboard trim"
                        } else ""

                        if (incidentalTrigger.isNotBlank()) {
                            val triggerQty = if (matQty > 0.0) matQty else if (item.unit == "lf") item.qty else 80.0
                            val triggerUnit = if (matUnit.isNotBlank()) matUnit else if (item.unit.isNotBlank()) item.unit else "lf"
                            val incidentals = TradeRelations.findIncidentalItems(incidentalTrigger, phase.id, triggerQty, triggerUnit, answerEffects)
                            phaseCalcLines.addAll(incidentals)
                        }
                    }
                }

                // Consolidated Primary Material Deduplication before pricing against CostBookDao
                val distinctLines = consolidatePhaseMaterialLines(phaseCalcLines, phase.id)
                for (calcLine in distinctLines) {
                    val isPrimaryBulk = isPrimaryBulkMaterialKey(primaryMaterialCategoryKey(calcLine.description, phase.id))
                    val isClientSupplied = calcLine.description.contains("client supplied", ignoreCase = true) ||
                        (isPrimaryBulk && answerEffects.flags["client_supplies_materials"] == true)

                    val displayDesc = if (isClientSupplied && !calcLine.description.contains("client supplied", ignoreCase = true)) {
                        "${calcLine.description} (client supplied)"
                    } else {
                        calcLine.description
                    }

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

                    // Strict protection: brad nails never belong in Paint
                    if ((phase.id == Phases.PAINT || phase.id.contains("paint")) &&
                        calcLine.description.contains("brad nail", ignoreCase = true)
                    ) {
                        continue
                    }

                    // Whole-project deduplication: contractor trash bags appear at most once across the job
                    if (displayDesc.contains("trash bag", ignoreCase = true) &&
                        lines.any { it.description.contains("trash bag", ignoreCase = true) }
                    ) {
                        continue
                    }

                    lines.add(
                        EstimateLineEntity(
                            id = UUID.randomUUID().toString(),
                            estimateId = estimateId,
                            phase = if (calcLine.phase.isNotBlank() && calcLine.phase == Phases.FINISH_CARPENTRY && phase.id.startsWith("demo")) Phases.FINISH_CARPENTRY else phase.id,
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

        // 3. Fees: Permit flat fee + Markup + Tax
        // Only charge permit fee if explicitly confirmed required. Default is $0.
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
                label = "Permits & Inspections Allowance",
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
                label = "Sales Tax",
                ratePct = 0.0,
                flatAmount = 0.0,
                appliesTo = "materials",
                hiddenFromCustomer = false,
                sortOrder = 30
            )
        )

        return BreakdownResult(lines, fees)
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
            val key = primaryMaterialCategoryKey(line.description, phaseId)
            val existing = grouped[key]
            if (existing == null) {
                grouped[key] = line
            } else {
                if (isPrimaryBulkMaterialKey(key)) {
                    if (line.confidence > existing.confidence || line.qty > existing.qty) {
                        grouped[key] = line
                    }
                } else {
                    if (line.description.equals(existing.description, ignoreCase = true)) {
                        grouped[key] = existing.copy(qty = Math.max(existing.qty, line.qty))
                    } else {
                        grouped["${key}_${line.description.hashCode()}"] = line
                    }
                }
            }
        }
        return grouped.values.toList()
    }

    private fun primaryMaterialCategoryKey(description: String, phaseId: String): String {
        val d = description.lowercase()
        val p = phaseId.lowercase()

        return when {
            p.contains("floor") && (d.contains("lvp") || d.contains("vinyl plank") || d.contains("laminate") || d.contains("hardwood") || d.contains("flooring carton") || d.contains("tile and thinset")) -> "primary_flooring_bulk"
            p.contains("drywall") && (d.contains("drywall panel") || d.contains("sheetrock") || d.contains("backer board") || d.contains("cement board")) -> "primary_drywall_bulk"
            p.contains("paint") && (d.contains("wall paint") || d.contains("latex") || d.contains("finish coat")) -> "primary_paint_bulk"
            p.contains("roof") && d.contains("shingle") -> "primary_roofing_bulk"
            p.contains("siding") && (d.contains("siding") || d.contains("clapboard") || d.contains("hardie")) -> "primary_siding_bulk"
            d.contains("sheathing") || d.contains("osb") || d.contains("plywood") -> "framing_sheathing"
            d.contains("ledger") -> "framing_ledger"
            d.contains("beam") -> "framing_beam"
            d.contains("rafter") -> "framing_rafter"
            d.contains("joist") -> "framing_joist"
            d.contains("stud") -> "framing_stud"
            else -> d.replace(Regex("""[^a-z0-9]"""), "_").trim('_')
        }
    }

    private fun isPrimaryBulkMaterialKey(key: String): Boolean {
        return key.endsWith("_bulk")
    }
}
