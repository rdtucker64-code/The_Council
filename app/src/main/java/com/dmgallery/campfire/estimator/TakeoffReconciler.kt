package com.dmgallery.campfire.estimator

/**
 * SCOPE-TO-TAKEOFF RECONCILER
 * ─────────────────────────────────────────────────────────────────────────────
 * Stage 6 of the "Chat Scopes, Code Does Math" estimator pivot:
 *  - Every approved scope phase/task is checked for coverage (labour/materials,
 *    or explicitly labour-only / customer-supplied / excluded).
 *  - Orphan material lines whose phase is NOT in the approved scope contract
 *    are flagged and removed (no silent scope additions after Ryan approves).
 *  - Surfaces visible uncertainty summary (unverified prices, needs measurement,
 *    allowances) for Ryan's review screen.
 */
object TakeoffReconciler {

    data class ReconciliationResult(
        val lines: List<EstimateLineEntity>,
        val warnings: List<String> = emptyList(),
        val gaps: List<String> = emptyList(),
        val removedOrphans: List<String> = emptyList()
    )

    fun reconcile(
        approvedScope: ScopeWorkflow,
        lines: List<EstimateLineEntity>
    ): ReconciliationResult {
        val activePhases = approvedScope.phases.filter { it.isIncluded && it.items.any { t -> t.isIncluded } }
        val approvedPhaseIds = activePhases.map { it.id.lowercase() }.toSet()

        val warnings = mutableListOf<String>()
        val gaps = mutableListOf<String>()
        val removedOrphans = mutableListOf<String>()
        val kept = mutableListOf<EstimateLineEntity>()

        // 1. Strip orphan lines outside approved scope phases
        for (line in lines) {
            val pLower = line.phase.lowercase()
            if (approvedPhaseIds.isNotEmpty() && pLower !in approvedPhaseIds) {
                removedOrphans.add("${line.description} (phase '${line.phase}' not in approved scope)")
                warnings.add("Removed orphan line outside approved scope: ${line.description} [${line.phase}]")
            } else {
                kept.add(line)
            }
        }

        // 2. Check every approved phase has coverage (labour or materials)
        val linesByPhase = kept.groupBy { it.phase.lowercase() }
        for (phase in activePhases) {
            val phaseLines = linesByPhase[phase.id.lowercase()].orEmpty()
            if (phaseLines.isEmpty()) {
                gaps.add("Approved phase '${phase.name}' has no labour or material lines — verify scope coverage.")
            } else {
                val materialBearingTasks = phase.items.filter { it.isIncluded && ScopeCostCalculator.isMaterialRequired(it, phase.id) }
                val hasMatLine = phaseLines.any { !it.unit.equals("HRS", ignoreCase = true) }
                if (materialBearingTasks.isNotEmpty() && !hasMatLine) {
                    warnings.add("Approved phase '${phase.name}' has material-bearing tasks but no material lines (labour-only or verify materials).")
                }
            }
        }

        // 3. Surface uncertainty visibility (unverified prices, allowances, needs measurement)
        val unverifiedCount = kept.count { it.priceUnverified && !it.owned && !it.excludeFromTotal && it.materialTotal > 0.0 }
        if (unverifiedCount > 0) {
            warnings.add("$unverifiedCount material line(s) use unverified placeholder/catalog prices — confirm against receipts.")
        }
        val unmeasuredLines = kept.filter { it.needsMeasurement }
        unmeasuredLines.forEach { l ->
            gaps.add("Needs measurement: ${l.description} (${l.basis.ifBlank { "quantity/unit missing" }})")
        }

        return ReconciliationResult(
            lines = kept,
            warnings = warnings.distinct(),
            gaps = gaps.distinct(),
            removedOrphans = removedOrphans
        )
    }
}
