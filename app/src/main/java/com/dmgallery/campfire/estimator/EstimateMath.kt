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

    /**
     * Distributes [markupAmount] across phases in proportion to each phase's pre-markup labour
     * (falling back to phase materials if total pre-markup labour is $0). Cent-level rounding
     * remainder is allocated to the largest phase so phase amounts sum exactly to [markupAmount].
     */
    fun distributeMarkupToPhases(
        phaseBases: List<Pair<String, Double>>,
        markupAmount: Double
    ): Map<String, Double> {
        val target = Money.round(markupAmount)
        if (phaseBases.isEmpty() || target == 0.0) {
            return phaseBases.associate { it.first to 0.0 }
        }
        val baseSum = phaseBases.sumOf { it.second.coerceAtLeast(0.0) }
        val shares = mutableMapOf<String, Double>()
        if (baseSum <= 0.0) {
            // Equal split fallback if all bases are zero
            val even = Money.round(target / phaseBases.size)
            phaseBases.forEach { (p, _) -> shares[p] = even }
        } else {
            phaseBases.forEach { (p, b) ->
                shares[p] = Money.round(target * (b.coerceAtLeast(0.0) / baseSum))
            }
        }
        val currentSum = Money.round(shares.values.sum())
        val delta = Money.round(target - currentSum)
        if (delta != 0.0) {
            val targetPhase = phaseBases.maxByOrNull { it.second }?.first ?: phaseBases.first().first
            shares[targetPhase] = Money.round((shares[targetPhase] ?: 0.0) + delta)
        }
        return shares
    }

    fun totals(
        lines: List<EstimateLineEntity>,
        resolvedFees: List<EstimateFeeEntity>
    ): EstimateTotals {
        val mat = subtotalMaterials(lines)
        val preMarkupLab = subtotalLabor(lines)
        val markupAmount = Money.round(resolvedFees.filter { it.kind == FeeKinds.MARKUP }.sumOf { it.computedAmount })
        val lab = Money.round(preMarkupLab + markupAmount)
        val nonMarkupFees = resolvedFees.filter { it.kind != FeeKinds.MARKUP }
        val visible = Money.round(nonMarkupFees.filter { !it.hiddenFromCustomer }.sumOf { it.computedAmount })
        val hidden = Money.round(nonMarkupFees.filter { it.hiddenFromCustomer }.sumOf { it.computedAmount })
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
     * Markup (Round Six) is distributed proportionally into each phase's labour
     * and never shown as a separate markup or "Other costs & fees" line on customer copies.
     */
    data class QuotePresentation(
        val mode: String,
        val phases: List<PresentedPhase>,
        val showItemizedLines: Boolean,
        val feesAsShown: List<FeeRow>,
        val rolledUpHiddenFees: Double,
        val totals: EstimateTotals,
        val hasUnmeasuredLines: Boolean = false,
        val unmeasuredDescriptions: List<String> = emptyList(),
        val preMarkupLabor: Double = totals.labor,
        val markupAmount: Double = 0.0
    )

    data class PresentedPhase(
        val phase: String,
        val label: String,
        val materials: Double,
        val labor: Double,
        val lines: List<EstimateLineEntity>,
        val preMarkupLabor: Double = labor,
        val markupShare: Double = 0.0
    )

    data class FeeRow(val label: String, val amount: Double)

    fun present(
        lines: List<EstimateLineEntity>,
        fees: List<EstimateFeeEntity>,
        mode: String,
        hideMarkup: Boolean
    ): QuotePresentation {
        val rawMat = subtotalMaterials(lines)
        val rawLab = subtotalLabor(lines)
        val resolved = resolveFees(fees, rawMat, rawLab)
        val totals = totals(lines, resolved)
        val markupAmount = Money.round(resolved.filter { it.kind == FeeKinds.MARKUP }.sumOf { it.computedAmount })
        val nonMarkupFees = resolved.filter { it.kind != FeeKinds.MARKUP }

        val grouped = lines.groupBy { it.phase }
            .entries
            .sortedBy { Phases.index(it.key) }

        val phaseRaw = grouped.map { (phase, group) ->
            val billable = group.filterNot { it.owned || it.excludeFromTotal }
            val pMat = Money.round(billable.sumOf { it.materialTotal })
            val pLab = Money.round(billable.sumOf { it.laborTotal })
            Triple(phase, group, pMat to pLab)
        }

        val totalPhaseLab = phaseRaw.sumOf { it.third.second }
        val markupBases = phaseRaw.map { (phase, _, pair) ->
            phase to if (totalPhaseLab > 0.0) pair.second else pair.first
        }
        val markupByPhase = distributeMarkupToPhases(markupBases, markupAmount)

        val phases = phaseRaw.map { (phase, group, pair) ->
            val (pMat, pLab) = pair
            val share = markupByPhase[phase] ?: 0.0
            PresentedPhase(
                phase = phase,
                label = Phases.display(phase),
                materials = pMat,
                labor = Money.round(pLab + share),
                lines = group.sortedWith(
                    compareBy<EstimateLineEntity> { line ->
                        val isLabor = line.unit.equals("HRS", ignoreCase = true) || (line.laborTotal > 0.0 && line.materialTotal == 0.0)
                        if (isLabor) 0 else 1
                    }
                        .thenByDescending { it.materialTotal }
                        .thenBy { it.sortOrder }
                ),
                preMarkupLabor = pLab,
                markupShare = share
            )
        }

        val visibleFees = nonMarkupFees.filter { !it.hiddenFromCustomer }
            .map { FeeRow(it.label, it.computedAmount) }

        val rolledUp = if (hideMarkup) {
            Money.round(nonMarkupFees.filter { it.hiddenFromCustomer }.sumOf { it.computedAmount })
        } else {
            Money.round(0.0)
        }

        val feesAsShown = if (hideMarkup) {
            visibleFees
        } else {
            visibleFees + nonMarkupFees.filter { it.hiddenFromCustomer }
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
            unmeasuredDescriptions = unmeasured,
            preMarkupLabor = rawLab,
            markupAmount = markupAmount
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
            ratePct = com.dmgallery.campfire.estimator.pdf.ContractorProfile.DEFAULT_MARKUP_PCT,
            flatAmount = 0.0,
            appliesTo = "materials",
            hiddenFromCustomer = true,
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
