package com.dmgallery.campfire.estimator

import java.util.UUID

/**
 * CODE-OWNED TAKEOFF VALIDATOR, PACKAGE ROUNDER & PRICER
 * ─────────────────────────────────────────────────────────────────────────────
 * Enforces "Chat Scopes, Code Does Math":
 *  - Rejects or visibly flags missing units, non-positive/NaN quantities, and
 *    absurd assembly quantities (never silently totaling them).
 *  - Enforces Ryan's settled rulings:
 *      * Never bill tarps or drop cloths (ram board / dust barriers allowed).
 *      * Respects explicit exclusions (e.g. headers, PT sill plate, removed scope).
 *      * Enforces $0 + "Customer supplied" on customer-supplied primaries while
 *        keeping contractor companions/fasteners billed.
 *      * Package-rounds retail packaged units UP to whole packages in code.
 *  - Prices from CostBook/receipts first; unmatched items use model placeholder
 *    only with `priceUnverified = true`.
 *  - Computes EVERY line total in code (`Money.round(qty * unitCost)`). Model
 *    totals are never accepted.
 */
object TakeoffValidator {

    data class ValidationResult(
        val lines: List<EstimateLineEntity>,
        val warnings: List<String> = emptyList(),
        val rejectedItems: List<String> = emptyList()
    )

    private val WHOLE_PACKAGE_UNITS = setOf(
        "ea", "sheet", "box", "roll", "bag", "gal", "pack", "carton", "bundle", "tube", "pail", "bucket", "kit"
    )

    private val TARP_OR_DROP_CLOTH_RE = Regex(
        """(?i)\b(?:tarps?|drop[\s-]?cloths?|canvas\s+drop)\b"""
    )

    private val ABSURD_QTY_UPPER_BOUNDS = mapOf(
        "sheet" to 2000.0,
        "gal" to 500.0,
        "box" to 500.0,
        "roll" to 500.0,
        "bag" to 1000.0,
        "ea" to 25000.0
    )

    /**
     * Rounds retail packaged quantities UP to whole packages in code.
     * Linear/area quantities (`lf`, `sqft`, `sq`, `lbs`) remain rounded to 2 decimals.
     */
    fun roundToPackage(qty: Double, canonicalUnit: String): Double {
        if (!qty.isFinite() || qty <= 0.0) return 0.0
        return if (canonicalUnit in WHOLE_PACKAGE_UNITS) {
            Math.ceil(qty)
        } else {
            Money.round(qty)
        }
    }

    fun validateAndPrice(
        proposedLines: List<JsonTakeoffEngine.ProposedTakeoffLine>,
        estimateId: String,
        approvedScope: ScopeWorkflow,
        facts: List<StructuredFact> = emptyList(),
        exclusions: List<String> = emptyList(),
        answerEffects: AnswerEffects = AnswerEffects(),
        costBookEntries: List<CostBookEntity> = emptyList(),
        startSortOrder: Int = 0
    ): ValidationResult {
        val out = mutableListOf<EstimateLineEntity>()
        val warnings = mutableListOf<String>()
        val rejected = mutableListOf<String>()
        var sortOrder = startSortOrder

        val supplyContext = SupplyContext.from(approvedScope.brief, answerEffects)
        val reuseContext = ReuseContext.from(approvedScope.brief, answerEffects)
        val combinedExclusions = (exclusions + approvedScope.removedItems)
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }

        val perimeterLf = facts.firstOrNull {
            it.key.equals("wall.perimeter_ft", ignoreCase = true) ||
                it.key.equals(TakeoffKeys.WALL_LINEAR_FT, ignoreCase = true)
        }?.numericValue() ?: answerEffects.takeoff[TakeoffKeys.WALL_LINEAR_FT]

        val seenKeys = mutableSetOf<String>()

        for (raw in proposedLines) {
            val cleanDesc = LineNamer.clean(raw.item)
            if (cleanDesc.isBlank()) continue
            val dLower = cleanDesc.lowercase()

            // 1. Settled ruling: NEVER bill tarps / drop cloths (ram board & dust barriers are billable)
            if (TARP_OR_DROP_CLOTH_RE.containsMatchIn(dLower) &&
                !dLower.contains("ram board") && !dLower.contains("dust barrier")
            ) {
                rejected.add("$cleanDesc (tarps/drop cloths are never billed)")
                continue
            }

            // 2. Enforce explicit exclusions (headers, PT sill/Tapcons, removed concepts) & per-category reuse
            if (matchesExclusion(dLower, combinedExclusions)) {
                rejected.add("$cleanDesc (excluded by scope/brief)")
                continue
            }
            if (reuseContext.isSuppressedByReuse(cleanDesc, raw.phase)) {
                rejected.add("$cleanDesc (suppressed: reusing existing item)")
                continue
            }

            // 3. Reject/flag missing unit or missing/negative/NaN quantity (never silently total)
            if (raw.malformedReason != null || raw.unit.isBlank() || raw.quantity == null || raw.quantity <= 0.0) {
                val reason = raw.malformedReason ?: "invalid quantity/unit"
                warnings.add("$cleanDesc: $reason — flagged for measurement and excluded from totals.")
                out.add(
                    EstimateLineEntity(
                        id = UUID.randomUUID().toString(),
                        estimateId = estimateId,
                        phase = raw.phase,
                        trade = raw.phase,
                        description = cleanDesc,
                        qty = 0.0,
                        unit = if (raw.unit.isBlank()) "ea" else CostBookMatcher.canonicalUnit(raw.unit),
                        materialUnitCost = 0.0,
                        laborUnitCost = 0.0,
                        wastePct = 0.0,
                        materialTotal = 0.0,
                        laborTotal = 0.0,
                        source = LineSource.MODEL,
                        confidence = 0.25,
                        sortOrder = sortOrder++,
                        needsMeasurement = true,
                        priceUnverified = true,
                        basis = raw.basis.ifBlank { "Flagged: $reason" }
                    )
                )
                continue
            }

            // 4. Customer-supplied check (from JSON supply field OR brief/answer SupplyContext)
            val isCustomerSupplied = raw.supply in setOf("customer", "client", "homeowner", "owner") ||
                LineNamer.isCustomerSupplied(cleanDesc) ||
                isPrimaryCoveredBySupplyContext(dLower, supplyContext)

            // 5. Unit normalization & package rounding in code
            val normUnit = CostBookMatcher.canonicalUnit(raw.unit)
            var effectiveQty = roundToPackage(raw.quantity, normUnit)
            var effectiveUnit = normUnit

            // 6. Absurd quantity sanity checks (upper bound + perimeter-scale wall framing floor)
            val upper = ABSURD_QTY_UPPER_BOUNDS[effectiveUnit]
            if (upper != null && effectiveQty > upper) {
                warnings.add("$cleanDesc: quantity $effectiveQty $effectiveUnit exceeds sanity range — flagged for review.")
                out.add(
                    EstimateLineEntity(
                        id = UUID.randomUUID().toString(),
                        estimateId = estimateId,
                        phase = raw.phase,
                        trade = raw.phase,
                        description = cleanDesc,
                        qty = 0.0,
                        unit = effectiveUnit,
                        materialUnitCost = 0.0,
                        laborUnitCost = 0.0,
                        wastePct = 0.0,
                        materialTotal = 0.0,
                        laborTotal = 0.0,
                        source = LineSource.MODEL,
                        confidence = 0.20,
                        sortOrder = sortOrder++,
                        needsMeasurement = true,
                        priceUnverified = true,
                        basis = "Flagged absurd quantity ($effectiveQty $effectiveUnit): ${raw.basis}".trim()
                    )
                )
                continue
            }

            if (perimeterLf != null && perimeterLf >= 40.0) {
                val isStud = dLower.contains("stud") && !dLower.contains("adhesive") && !dLower.contains("bay")
                val isSheathing = (dLower.contains("osb") || dLower.contains("sheathing") || dLower.contains("plywood")) && effectiveUnit == "sheet"
                if (isStud && effectiveQty <= 5.0) {
                    warnings.add("$cleanDesc: proposed qty $effectiveQty $effectiveUnit is absurdly low for ${Money.round(perimeterLf)} lf perimeter — flagged for verification.")
                    out.add(
                        EstimateLineEntity(
                            id = UUID.randomUUID().toString(),
                            estimateId = estimateId,
                            phase = raw.phase,
                            trade = raw.phase,
                            description = cleanDesc,
                            qty = 0.0,
                            unit = effectiveUnit,
                            materialUnitCost = 0.0,
                            laborUnitCost = 0.0,
                            wastePct = 0.0,
                            materialTotal = 0.0,
                            laborTotal = 0.0,
                            source = LineSource.MODEL,
                            confidence = 0.20,
                            sortOrder = sortOrder++,
                            needsMeasurement = true,
                            priceUnverified = true,
                            basis = "Flagged absurd stud count ($effectiveQty for ${Money.round(perimeterLf)} lf perimeter)"
                        )
                    )
                    continue
                }
                if (isSheathing && effectiveQty <= 4.0) {
                    warnings.add("$cleanDesc: proposed qty $effectiveQty $effectiveUnit is absurdly low for ${Money.round(perimeterLf)} lf perimeter — flagged for verification.")
                    out.add(
                        EstimateLineEntity(
                            id = UUID.randomUUID().toString(),
                            estimateId = estimateId,
                            phase = raw.phase,
                            trade = raw.phase,
                            description = cleanDesc,
                            qty = 0.0,
                            unit = effectiveUnit,
                            materialUnitCost = 0.0,
                            laborUnitCost = 0.0,
                            wastePct = 0.0,
                            materialTotal = 0.0,
                            laborTotal = 0.0,
                            source = LineSource.MODEL,
                            confidence = 0.20,
                            sortOrder = sortOrder++,
                            needsMeasurement = true,
                            priceUnverified = true,
                            basis = "Flagged absurd sheathing count ($effectiveQty sheets for ${Money.round(perimeterLf)} lf perimeter)"
                        )
                    )
                    continue
                }
            }

            // 7. Deduplicate identical normalized items within the same phase
            val dedupeKey = "${raw.phase.lowercase()}|${dLower.replace(Regex("""[^a-z0-9]+"""), " ").trim()}"
            if (dedupeKey in seenKeys) {
                rejected.add("$cleanDesc (duplicate in phase ${raw.phase})")
                continue
            }
            seenKeys.add(dedupeKey)

            // 8. Pricing from CostBook / receipts first; code computes exact line total
            var unitCost = 0.0
            var source = LineSource.MODEL
            var priceUnverified = false
            var finalDesc = cleanDesc
            var basisText = raw.basis

            if (isCustomerSupplied) {
                finalDesc = if (LineNamer.isCustomerSupplied(cleanDesc)) cleanDesc else "$cleanDesc - Customer supplied"
                unitCost = 0.0
                source = LineSource.BRIEF
                priceUnverified = false
                if (basisText.isBlank()) basisText = "Customer supplied primary material ($0)"
            } else {
                val match = CostBookMatcher.match(
                    searchTerm = raw.searchTerm.ifBlank { null },
                    itemDescription = cleanDesc,
                    requestedQty = effectiveQty,
                    requestedUnit = effectiveUnit,
                    entries = costBookEntries
                )
                if (match != null) {
                    effectiveQty = roundToPackage(match.effectiveQty, match.effectiveUnit)
                    effectiveUnit = match.effectiveUnit
                    unitCost = Money.round(match.unitCost)
                    source = if (match.matchedEntry.sampleCount > 0) LineSource.RECEIPT else LineSource.COST_BOOK
                    priceUnverified = match.matchedEntry.sampleCount <= 0
                    if (priceUnverified) {
                        warnings.add("$cleanDesc: matched seed catalog price (${Money.fmt(unitCost)}/$effectiveUnit) — verify against receipt.")
                    }
                    if (basisText.isBlank()) {
                        basisText = "Matched ${match.matchedEntry.canonicalName} (${LineSource.displayLabel(source)})"
                    }
                } else {
                    unitCost = Money.round(raw.estimatedUnitCost.coerceAtLeast(0.0))
                    source = LineSource.MODEL
                    priceUnverified = true
                    if (unitCost > 0.0) {
                        PriceSanity.installedRateWarning(cleanDesc, effectiveUnit, unitCost)?.let { warnings.add(it) }
                        warnings.add("$cleanDesc: unverified placeholder price (${Money.fmt(unitCost)}/$effectiveUnit) — confirm against receipt.")
                    } else {
                        warnings.add("$cleanDesc: no receipt/cost-book price found — enter unit price.")
                    }
                }
            }

            val lineMatTotal = if (isCustomerSupplied) 0.0 else Money.round(effectiveQty * unitCost)

            out.add(
                EstimateLineEntity(
                    id = UUID.randomUUID().toString(),
                    estimateId = estimateId,
                    phase = raw.phase,
                    trade = raw.phase,
                    description = finalDesc,
                    qty = effectiveQty,
                    unit = effectiveUnit,
                    materialUnitCost = unitCost,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    materialTotal = lineMatTotal,
                    laborTotal = 0.0,
                    source = source,
                    confidence = raw.confidence,
                    sortOrder = sortOrder++,
                    needsMeasurement = false,
                    priceUnverified = priceUnverified,
                    basis = basisText
                )
            )
        }

        return ValidationResult(lines = out, warnings = warnings.distinct(), rejectedItems = rejected)
    }

    private fun matchesExclusion(descLower: String, exclusionsLower: List<String>): Boolean {
        for (ex in exclusionsLower) {
            when {
                ex.contains("header") && descLower.contains("header") -> return true
                (ex.contains("sill") || ex.contains("pressure-treated sill") || ex.contains("pt sill")) &&
                    (descLower.contains("pt sill") || descLower.contains("pressure-treated sill") ||
                        descLower.contains("tapcon") || descLower.contains("wedge anchor")) -> return true
                ex.contains("interior wall") && (descLower.contains("interior wall") || descLower.contains("partition")) -> return true
                ex.contains("new joist") && descLower.contains("joist") && !descLower.contains("hanger") && !descLower.contains("rim") -> return true
                ex.length >= 4 && descLower.contains(ex) -> return true
            }
        }
        return false
    }

    private fun isPrimaryCoveredBySupplyContext(descLower: String, ctx: SupplyContext): Boolean {
        val isCompanion = descLower.contains("screw") || descLower.contains("nail") || descLower.contains("hanger") ||
            descLower.contains("bolt") || descLower.contains("fastener") || descLower.contains("adhesive") ||
            descLower.contains("caulk") || descLower.contains("silicone") || descLower.contains("tape") ||
            descLower.contains("mortar") || descLower.contains("grout") || descLower.contains("thinset") ||
            descLower.contains("shim") || descLower.contains("flashing")
        if (isCompanion) return false
        return ctx.suppliesLine(descLower)
    }
}
