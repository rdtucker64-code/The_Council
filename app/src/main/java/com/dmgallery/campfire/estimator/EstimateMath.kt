package com.dmgallery.campfire.estimator

/**
 * ESTIMATE ARITHMETIC
 * ─────────────────────────────────────────────────────────────────────────────
 * Every dollar on screen is computed here. Pure functions, no I/O, no model.
 * Keeping this isolated means the totals are unit-testable, which is the only
 * way an estimate is defensible when a client disputes it three months later.
 *
 * Order of operations (deliberate, documented, and configurable via fee rows):
 *   1. materials subtotal   = Σ line.materialTotal
 *   2. labour subtotal      = Σ line.laborTotal
 *   3. markup / overhead    = rate × (appliesTo base)     [chargeable, hideable]
 *   4. flat fees            = permits, disposal, equipment, mobilization
 *   5. contingency          = rate × subtotal
 *   6. tax                  = rate × materials (+ labour if configured)
 *   7. grand total
 *
 * The "hide markup" toggle NEVER changes what the customer pays — it only
 * decides whether markup is presented as its own line or folded into a single
 * "Other costs & fees" figure. Hidden fees are still charged.
 */

data class PhaseSummary(
    val phase: String,
    val materials: Double,
    val labor: Double,
    val lineCount: Int
) {
    val total: Double get() = Money.round(materials + labor)
}

data class EstimateTotals(
    val materials: Double,
    val labor: Double,
    val visibleFees: Double,
    val hiddenFees: Double,
    val grandTotal: Double
) {
    /** What the customer sees when markup is collapsed away. */
    val totalAsShown: Double get() = grandTotal
}

object EstimateMath {

    /** Sums lines into phase buckets in canonical phase order (owned/excluded lines contribute $0). */
    fun phaseSummaries(lines: List<EstimateLineEntity>): List<PhaseSummary> =
        lines.groupBy { it.phase }
            .map { (phase, group) ->
                val billable = group.filterNot { it.owned || it.excludeFromTotal }
                PhaseSummary(
                    phase = phase,
                    materials = Money.round(billable.sumOf { it.materialTotal }),
                    labor = Money.round(billable.sumOf { it.laborTotal }),
                    lineCount = group.size
                )
            }
            .sortedBy { Phases.index(it.phase) }

    fun subtotalMaterials(lines: List<EstimateLineEntity>): Double =
        Money.round(lines.filterNot { it.owned || it.excludeFromTotal }.sumOf { it.materialTotal })

    fun subtotalLabor(lines: List<EstimateLineEntity>): Double =
        Money.round(lines.filterNot { it.owned || it.excludeFromTotal }.sumOf { it.laborTotal })

    /**
     * Drops legacy duplicate overhead fees if an explicit editable Markup fee is present.
     */
    fun sanitizeFees(fees: List<EstimateFeeEntity>): List<EstimateFeeEntity> {
        val hasExplicitMarkup = fees.any { it.label.equals("Markup", ignoreCase = true) }
        return if (hasExplicitMarkup) {
            fees.filterNot { it.label.contains("Contractor overhead", ignoreCase = true) || it.label.contains("overhead & profit", ignoreCase = true) }
        } else {
            fees
        }
    }

    /**
     * Resolves each fee's `computedAmount` from its rate/flat shape.
     * Returns new fee rows; the input list is not mutated.
     */
    fun resolveFees(
        fees: List<EstimateFeeEntity>,
        materials: Double,
        labor: Double
    ): List<EstimateFeeEntity> {
        val subtotal = materials + labor
        val clean = sanitizeFees(fees)
        return clean.map { fee ->
            val base = when (fee.appliesTo) {
                "materials" -> materials
                "labor" -> labor
                else -> subtotal
            }
            val amount = if (fee.flatAmount > 0.0) {
                fee.flatAmount
            } else {
                Money.round(base * fee.ratePct)
            }
            fee.copy(computedAmount = amount)
        }
    }

    fun totals(
        lines: List<EstimateLineEntity>,
        resolvedFees: List<EstimateFeeEntity>
    ): EstimateTotals {
        val mat = subtotalMaterials(lines)
        val lab = subtotalLabor(lines)
        val visible = Money.round(resolvedFees.filter { !it.hiddenFromCustomer }.sumOf { it.computedAmount })
        val hidden = Money.round(resolvedFees.filter { it.hiddenFromCustomer }.sumOf { it.computedAmount })
        return EstimateTotals(
            materials = mat,
            labor = lab,
            visibleFees = visible,
            hiddenFees = hidden,
            grandTotal = Money.round(mat + lab + visible + hidden)
        )
    }

    /**
     * What the printed quote shows. This is the whole point of the two display
     * toggles, expressed as data rather than UI branches:
     *
     *  ITEMIZED       → every line, grouped by phase
     *  PHASE_SUMMARY  → one "Materials / Labor" row per phase
     *
     * and independently, `hideMarkup` collapses hidden fee rows into one
     * "Other costs & fees" figure.
     */
    data class QuotePresentation(
        val mode: String,
        val phases: List<PresentedPhase>,
        val showItemizedLines: Boolean,
        val feesAsShown: List<FeeRow>,
        val rolledUpHiddenFees: Double,
        val totals: EstimateTotals,
        val hasUnmeasuredLines: Boolean = false,
        val unmeasuredDescriptions: List<String> = emptyList()
    )

    data class PresentedPhase(
        val phase: String,
        val label: String,
        val materials: Double,
        val labor: Double,
        val lines: List<EstimateLineEntity>
    )

    data class FeeRow(val label: String, val amount: Double)

    fun present(
        lines: List<EstimateLineEntity>,
        fees: List<EstimateFeeEntity>,
        mode: String,
        hideMarkup: Boolean
    ): QuotePresentation {
        val resolved = resolveFees(fees, subtotalMaterials(lines), subtotalLabor(lines))
        val totals = totals(lines, resolved)

        val phases = lines.groupBy { it.phase }
            .map { (phase, group) ->
                val billable = group.filterNot { it.owned || it.excludeFromTotal }
                PresentedPhase(
                    phase = phase,
                    label = Phases.display(phase),
                    materials = Money.round(billable.sumOf { it.materialTotal }),
                    labor = Money.round(billable.sumOf { it.laborTotal }),
                    lines = group.sortedWith(
                        compareBy<EstimateLineEntity> { line ->
                            val isLabor = line.unit.equals("HRS", ignoreCase = true) || (line.laborTotal > 0.0 && line.materialTotal == 0.0)
                            if (isLabor) 0 else 1
                        }
                            .thenByDescending { it.materialTotal }
                            .thenBy { it.sortOrder }
                    )
                )
            }
            .sortedBy { Phases.index(it.phase) }

        val visibleFees = resolved.filter { !it.hiddenFromCustomer }
            .map { FeeRow(it.label, it.computedAmount) }

        val rolledUp = if (hideMarkup) {
            Money.round(resolved.filter { it.hiddenFromCustomer }.sumOf { it.computedAmount })
        } else {
            // Not hidden: show them as ordinary named rows.
            Money.round(0.0)
        }

        val feesAsShown = if (hideMarkup) {
            visibleFees
        } else {
            visibleFees + resolved.filter { it.hiddenFromCustomer }
                .map { FeeRow(it.label, it.computedAmount) }
        }

        val unmeasured = lines
            .filter {
                it.needsMeasurement && !it.owned && !it.excludeFromTotal &&
                    it.materialUnitCost <= 0.0 && !LineNamer.isCustomerSupplied(it.description)
            }
            .map { LineNamer.clean(it.description) }

        return QuotePresentation(
            mode = mode,
            phases = phases,
            showItemizedLines = mode == DisplayMode.ITEMIZED,
            feesAsShown = feesAsShown,
            rolledUpHiddenFees = rolledUp,
            totals = totals,
            hasUnmeasuredLines = unmeasured.isNotEmpty(),
            unmeasuredDescriptions = unmeasured
        )
    }

    /**
     * Reprices all labor lines proportionally to match a new single-man duration in days (days * 8 hrs),
     * placing any rounding delta on the largest labor line so total hours equal days * 8 exactly.
     * Marks labor descriptions as confirmed ("Labor").
     */
    fun repriceLaborForDurationDays(
        lines: List<EstimateLineEntity>,
        newDays: Double
    ): List<EstimateLineEntity> {
        if (newDays <= 0.0) return emptyList()
        val laborLines = lines.filter {
            it.unit.equals("HRS", ignoreCase = true) || (it.laborTotal > 0.0 && it.materialTotal == 0.0)
        }
        if (laborLines.isEmpty()) return emptyList()

        val targetHours = Money.round(newDays * 8.0)
        val currentTotal = laborLines.sumOf { it.qty }.coerceAtLeast(0.0)
        val updated = laborLines.map { line ->
            val share = if (currentTotal > 0.0) line.qty / currentTotal else (1.0 / laborLines.size)
            val newQty = Money.round(targetHours * share).coerceAtLeast(0.5)
            val newDesc = if (line.description.contains("est. from tasks", ignoreCase = true)) "Labor" else line.description
            line.copy(
                description = newDesc,
                qty = newQty,
                laborTotal = Money.round(newQty * line.laborUnitCost)
            )
        }.toMutableList()

        val sum = Money.round(updated.sumOf { it.qty })
        val delta = Money.round(targetHours - sum)
        if (delta != 0.0) {
            val maxIdx = updated.indices.maxByOrNull { updated[it].qty } ?: 0
            val best = updated[maxIdx]
            val adjustedQty = Money.round(best.qty + delta)
            if (adjustedQty >= 0.5) {
                updated[maxIdx] = best.copy(
                    qty = adjustedQty,
                    laborTotal = Money.round(adjustedQty * best.laborUnitCost)
                )
            }
        }
        return updated
    }

    /**
     * Default fee set for an estimate matching SimplyWise:
     * - Markup (in "Other"): editable percentage or flat amount, default 0.00% ($0.00)
     * - Fees (in "Tax & Fees"): editable flat amount or percentage, default $0.00
     * - Tax (in "Tax & Fees"): editable percentage or flat amount, default 0.00% ($0.00)
     *
     * No hidden fees or hardcoded markups: only the contractor's editable settings.
     */
    fun defaultFees(estimateId: String): List<EstimateFeeEntity> = listOf(
        EstimateFeeEntity(
            id = java.util.UUID.randomUUID().toString(),
            estimateId = estimateId,
            kind = FeeKinds.MARKUP,
            label = "Markup",
            ratePct = 0.0,
            flatAmount = 0.0,
            appliesTo = "subtotal",
            hiddenFromCustomer = false,
            sortOrder = 10
        ),
        EstimateFeeEntity(
            id = java.util.UUID.randomUUID().toString(),
            estimateId = estimateId,
            kind = FeeKinds.PERMIT,
            label = "Fees",
            ratePct = 0.0,
            flatAmount = 0.0,
            appliesTo = "subtotal",
            hiddenFromCustomer = false,
            sortOrder = 20
        ),
        EstimateFeeEntity(
            id = java.util.UUID.randomUUID().toString(),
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

    /** Recomputes and returns the persisted summary fields for an estimate. */
    fun summarize(
        lines: List<EstimateLineEntity>,
        fees: List<EstimateFeeEntity>
    ): EstimateEntityTotals {
        val resolved = resolveFees(fees, subtotalMaterials(lines), subtotalLabor(lines))
        val t = totals(lines, resolved)
        return EstimateEntityTotals(
            materials = t.materials,
            labor = t.labor,
            fees = Money.round(t.visibleFees + t.hiddenFees),
            grandTotal = t.grandTotal
        )
    }

    data class EstimateEntityTotals(
        val materials: Double,
        val labor: Double,
        val fees: Double,
        val grandTotal: Double
    )
}
