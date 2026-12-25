package com.dmgallery.campfire.estimator

import java.util.UUID

/**
 * SCOPE-TO-TAKEOFF RECONCILER
 * ─────────────────────────────────────────────────────────────────────────────
 * Post-takeoff code-owned gate ("Chat Scopes, Code Does Math"):
 *  1. Strips orphan lines outside approved scope phases.
 *  2. Collapses duplicate primary & lumber lines across phases (preserving
 *     distinct lumber sizes; merging genuine split quantities into the owner
 *     phase with audit basis; ensuring Drywall never re-bills framing lumber;
 *     removing generic framing lumber when named studs/plates exist).
 *  3. Bans/replaces generic primary lines ("Materials and supplies",
 *     "Framing materials & lumber", "Project materials allowance") with named
 *     primaries or flags any generic allowance above the $50 incidental cap.
 *  4. Verifies every brief/scope-named required primary (flooring, door, trim,
 *     vanity, window, tile, shower, etc.) is covered by a named priced line,
 *     a $0 customer-supplied line, or explicit reuse/exclusion. When missing,
 *     adds a named unverified allowance line (basis: "Missing from takeoff —
 *     confirm price") AND emits a visible missing-primary gap blocking silent
 *     approval. Rough-opening/install wording and generic lines NEVER count.
 *  5. Verifies remove-and-replace primaries have explicit install phase/labour.
 */
object TakeoffReconciler {

    data class RequiredPrimary(
        val category: String,
        val displayName: String,
        val expectedPhase: String,
        val unit: String = "ea",
        val qty: Double = 1.0,
        val qtyKnown: Boolean = false,
        val isRemoveAndReplace: Boolean = false,
        val isCustomerSupplied: Boolean = false,
        val isReused: Boolean = false,
        val isExcluded: Boolean = false
    )

    data class ReconciliationResult(
        val lines: List<EstimateLineEntity>,
        val warnings: List<String> = emptyList(),
        val gaps: List<String> = emptyList(),
        val removedOrphans: List<String> = emptyList(),
        val missingPrimaries: List<String> = emptyList(),
        val collapsedDuplicates: List<String> = emptyList()
    )

    private val GENERIC_LINE_NAMES = setOf(
        "materials and supplies",
        "framing materials & lumber",
        "framing lumber and backing materials",
        "project materials and supplies allowance",
        "project materials allowance",
        "hardware and components"
    )

    private val LUMBER_DIM_RE = Regex("""\b([1246])\s*x\s*(4|6|8|10|12)\b""", RegexOption.IGNORE_CASE)
    private val REMOVE_REPLACE_RE = Regex(
        """(?i)\b(?:remove\s+and\s+replace|tear\s+out\s+and\s+replace|rip\s+out\s+and\s+replace|strip\s+and\s+replace|remove\b[^.\n]{0,40}\binstall\s+new|replace\s+(?:existing\s+|old\s+)?)\b"""
    )

    fun isGenericLine(description: String): Boolean {
        val d = LineNamer.clean(description).lowercase().trim()
        return d in GENERIC_LINE_NAMES ||
            d.startsWith("materials and supplies") ||
            d.startsWith("project materials") ||
            d.startsWith("framing materials & lumber")
    }

    /**
     * Extracts brief-named required primaries across general residential trades.
     */
    fun extractRequiredPrimaries(
        brief: String,
        approvedScope: ScopeWorkflow? = null,
        answerEffects: AnswerEffects = AnswerEffects()
    ): List<RequiredPrimary> {
        val lower = brief.lowercase()
        val reuseCtx = ReuseContext.from(brief, answerEffects)
        val supplyCtx = SupplyContext.from(brief, answerEffects)
        val isRemoveReplace = REMOVE_REPLACE_RE.containsMatchIn(lower)
        val out = mutableListOf<RequiredPrimary>()

        val sqftFromBrief = Regex("""\b(\d+(?:\.\d+)?)\s*(?:sq\s*ft|sqft|sf|square\s*feet)\b""").find(lower)?.groupValues?.get(1)?.toDoubleOrNull()
        val lfFromBrief = Regex("""\b(\d+(?:\.\d+)?)\s*(?:lf|lnft|linear\s*(?:ft|feet))\b""").find(lower)?.groupValues?.get(1)?.toDoubleOrNull()

        fun add(
            category: String,
            displayName: String,
            expectedPhase: String,
            unit: String = "ea",
            qty: Double = 1.0,
            qtyKnown: Boolean = false,
            custSupplied: Boolean = false,
            reused: Boolean = false,
            excluded: Boolean = false,
            removeReplace: Boolean = isRemoveReplace
        ) {
            if (out.none { it.category == category }) {
                out.add(
                    RequiredPrimary(
                        category = category,
                        displayName = displayName,
                        expectedPhase = expectedPhase,
                        unit = unit,
                        qty = qty,
                        qtyKnown = qtyKnown,
                        isRemoveAndReplace = removeReplace,
                        isCustomerSupplied = custSupplied,
                        isReused = reused,
                        isExcluded = excluded
                    )
                )
            }
        }

        // 1. Flooring (LVP, vinyl plank, tile, hardwood, laminate, carpet)
        val floorQty = answerEffects.takeoff[TakeoffKeys.FLOOR_SQFT] ?: sqftFromBrief ?: 0.0
        when {
            Regex("""\b(?:lvp|luxury\s+vinyl|vinyl\s+plank|click[\s-]?lock)\b""").containsMatchIn(lower) -> {
                add(
                    category = "flooring",
                    displayName = "LVP click-lock flooring",
                    expectedPhase = Phases.FLOORING,
                    unit = "sqft",
                    qty = floorQty,
                    qtyKnown = floorQty > 0.0,
                    custSupplied = supplyCtx.supplies(SupplyContext.Category.FLOORING),
                    reused = reuseCtx.reuseFlooring,
                    excluded = Phases.FLOORING in answerEffects.excludePhases
                )
            }
            Regex("""\b(?:porcelain|ceramic|floor)\s+tile\b|\btile\s+floor""").containsMatchIn(lower) -> {
                add(
                    category = "flooring",
                    displayName = "Porcelain / ceramic floor tile",
                    expectedPhase = Phases.FLOORING,
                    unit = "sqft",
                    qty = floorQty,
                    qtyKnown = floorQty > 0.0,
                    custSupplied = supplyCtx.supplies(SupplyContext.Category.FLOORING),
                    reused = reuseCtx.reuseFlooring,
                    excluded = Phases.FLOORING in answerEffects.excludePhases
                )
            }
            Regex("""\b(?:hardwood|engineered\s+wood|laminate)\s+floor""").containsMatchIn(lower) -> {
                add(
                    category = "flooring",
                    displayName = "Finish flooring planks",
                    expectedPhase = Phases.FLOORING,
                    unit = "sqft",
                    qty = floorQty,
                    qtyKnown = floorQty > 0.0,
                    custSupplied = supplyCtx.supplies(SupplyContext.Category.FLOORING),
                    reused = reuseCtx.reuseFlooring,
                    excluded = Phases.FLOORING in answerEffects.excludePhases
                )
            }
        }

        // 2. Door (exclude shower door / glass door / threshold-only references)
        val doorNamed = Regex("""\b(?:\d{2}\s*[xX×]\s*\d{2}\s+)?(?:pre[\s-]?hung\s+|interior\s+|exterior\s+|entry\s+|bedroom\s+|closet\s+|hollow[\s-]?core\s+|solid[\s-]?core\s+)?doors?\b""").containsMatchIn(lower) &&
            !Regex("""\b(?:door\s+threshold|to\s+the\s+door|shower\s+door|glass\s+door|doorway\s+transition)\b""").containsMatchIn(lower)
        if (doorNamed) {
            val sizeMatch = Regex("""\b(\d{2}\s*[xX×]\s*\d{2})\s*(?:in\.?\s*)?(?:pre[\s-]?hung\s+|interior\s+|exterior\s+)?door\b""").find(lower)
            val doorLabel = if (sizeMatch != null) "Pre-hung ${sizeMatch.groupValues[1].replace(" ", "")} door unit" else "Pre-hung door unit"
            val doorCount = Regex("""\b(\d+)\s+(?:new\s+|replacement\s+|pre[\s-]?hung\s+|interior\s+|exterior\s+)?doors?\b""").find(lower)?.groupValues?.get(1)?.toDoubleOrNull() ?: 1.0
            add(
                category = "door",
                displayName = doorLabel,
                expectedPhase = Phases.WINDOWS_DOORS,
                unit = "ea",
                qty = doorCount,
                qtyKnown = true,
                custSupplied = LineNamer.isCustomerSupplied(lower) && Regex("""(?i)(?:customer|client|homeowner)[\s-]*(?:supplied|provided)[^.\n,;]{0,25}door""").containsMatchIn(lower),
                reused = reuseCtx.reuseDoor,
                excluded = Phases.WINDOWS_DOORS in answerEffects.excludePhases
            )
        }

        // 3. Window
        if (Regex("""\b(?:replacement\s+|vinyl\s+|double[\s-]?hung\s+|casement\s+|new\s+)?windows?\b""").containsMatchIn(lower) &&
            !Regex("""\bno\s+windows?\b""").containsMatchIn(lower)
        ) {
            val winCount = Regex("""\b(\d+)\s+(?:(?:new|replacement|vinyl|wood|double[\s-]?hung|casement|awning|picture)\s+){0,3}windows?\b""").find(lower)?.groupValues?.get(1)?.toDoubleOrNull() ?: 1.0
            add(
                category = "window",
                displayName = "Replacement window unit",
                expectedPhase = Phases.WINDOWS_DOORS,
                unit = "ea",
                qty = winCount,
                qtyKnown = true,
                excluded = Phases.WINDOWS_DOORS in answerEffects.excludePhases
            )
        }

        // 4. Trim / Baseboard / Casing (never match lawn/yard/hedge/edge trimming)
        val isLawnOrYardTrim = Regex("""\b(?:mow|lawn|yard|grass|weed|hedge|bush|shrub|tree|edge|edging|landscap)\b""").containsMatchIn(lower) &&
            !Regex("""\b(?:baseboards?|interior\s+trim|door\s+trim|window\s+trim|casing|molding|moulding)\b""").containsMatchIn(lower)
        val trimNamed = !isLawnOrYardTrim && (
            Regex("""\b(?:baseboards?|interior\s+trim|door\s+trim|window\s+trim|casing|shoe\s+molding|quarter\s+round|crown\s+molding)\b""").containsMatchIn(lower) ||
                (Regex("""\btrim\b""").containsMatchIn(lower) && !Regex("""\b(?:trim\s*kit|shower\s+trim|valve\s+trim|no\s+trim|exclude\s+trim|trim\s+edges?|trim\s+grass|trim\s+hedges?|trim\s+bushes?)\b""").containsMatchIn(lower))
            )
        if (trimNamed) {
            add(
                category = "trim",
                displayName = "Interior trim & baseboard molding",
                expectedPhase = Phases.FINISH_CARPENTRY,
                unit = "lf",
                qty = lfFromBrief ?: 0.0,
                qtyKnown = (lfFromBrief ?: 0.0) > 0.0,
                reused = reuseCtx.reuseTrim,
                excluded = Phases.FINISH_CARPENTRY in answerEffects.excludePhases ||
                    Regex("""\b(?:no|without|exclude)\s+(?:new\s+)?(?:trim|baseboard)\b""").containsMatchIn(lower)
            )
        }

        // 5. Vanity / Sink / Toilet / Shower
        if (Regex("""\bvanity(?:\s+cabinet)?\b""").containsMatchIn(lower)) {
            add(
                category = "vanity",
                displayName = "Bathroom vanity cabinet & top",
                expectedPhase = Phases.FIXTURES,
                unit = "ea",
                qty = 1.0,
                qtyKnown = true,
                custSupplied = supplyCtx.supplies(SupplyContext.Category.FIXTURE),
                reused = reuseCtx.reuseFixtures && Regex("""(?i)(?:reuse|keep)[^.\n,;]{0,20}vanity""").containsMatchIn(lower)
            )
        }
        if (Regex("""\b(?:pedestal\s+sink|bathroom\s+sink|kitchen\s+sink)\b""").containsMatchIn(lower)) {
            add(
                category = "sink",
                displayName = "Sink fixture & faucet",
                expectedPhase = Phases.FIXTURES,
                unit = "ea",
                qty = 1.0,
                qtyKnown = true,
                custSupplied = supplyCtx.supplies(SupplyContext.Category.FIXTURE),
                reused = reuseCtx.reuseFixtures && Regex("""(?i)(?:reuse|keep)[^.\n,;]{0,20}sink""").containsMatchIn(lower)
            )
        }
        if (Regex("""\bshower\s*(?:stall|pan|base|enclosure|unit)\b""").containsMatchIn(lower)) {
            add(
                category = "shower",
                displayName = "Shower stall / enclosure unit",
                expectedPhase = Phases.FIXTURES,
                unit = "ea",
                qty = 1.0,
                qtyKnown = true,
                custSupplied = supplyCtx.supplies(SupplyContext.Category.FIXTURE)
            )
        }
        if (Regex("""\btoilet\b""").containsMatchIn(lower) && !Regex("""\bno\s+toilet\b""").containsMatchIn(lower)) {
            add(
                category = "toilet",
                displayName = "Toilet fixture",
                expectedPhase = Phases.FIXTURES,
                unit = "ea",
                qty = 1.0,
                qtyKnown = true,
                custSupplied = supplyCtx.supplies(SupplyContext.Category.FIXTURE),
                reused = reuseCtx.reuseFixtures && Regex("""(?i)(?:reuse|keep)[^.\n,;]{0,20}toilet""").containsMatchIn(lower)
            )
        }

        return out
    }

    /**
     * Canonicalizes a material line into a `(familyKey, dimensionToken)` pair for
     * cross-phase duplicate detection. Distinct lumber sizes (2x4 vs 2x8 vs 2x12)
     * produce distinct keys and are NEVER collapsed together.
     */
    internal fun canonicalPrimaryFamily(description: String): String? {
        val d = LineNamer.clean(description).lowercase()
        if (d.contains("hanger") || d.contains("nail") || d.contains("screw") ||
            d.contains("caulk") || d.contains("tape") || d.contains("mud") ||
            d.contains("compound") || d.contains("adhesive") || d.contains("primer")
        ) {
            return null
        }

        val dim = LUMBER_DIM_RE.find(d)?.let { "${it.groupValues[1]}x${it.groupValues[2]}" }
        return when {
            isGenericLine(d) && d.contains("framing") -> "lumber_generic"
            d.contains("bottom plate") || d.contains("sill plate") -> "lumber_bottom_plate_${dim ?: "std"}"
            d.contains("top plate") -> "lumber_top_plate_${dim ?: "std"}"
            d.contains("stud") || (dim != null && (d.contains("framing") || d.contains("kd") || d.contains("spf") || d.contains("lumber")) && !d.contains("stringer") && !d.contains("rim") && !d.contains("beam") && !d.contains("ledger") && !d.contains("post")) -> {
                "lumber_stud_${dim ?: "std"}"
            }
            d.contains("stringer") -> "lumber_stringer_${dim ?: "2x12"}"
            d.contains("rim joist") || d.contains("rim board") -> "lumber_rim_${dim ?: "2x8"}"
            d.contains("beam") || d.contains("header") -> "lumber_beam_${dim ?: "std"}"
            d.contains("post") && !d.contains("base") && !d.contains("cap") -> "lumber_post_${dim ?: "4x4"}"
            d.contains("lvp") || d.contains("vinyl plank") -> "primary_lvp"
            d.contains("baseboard") || (d.contains("trim") && !d.contains("trim kit") && !d.contains("shower")) -> "primary_trim"
            ScopeCostCalculator.isDoorOrWindowUnitDescription(d) && d.contains("door") -> "primary_door"
            else -> null
        }
    }

    /**
     * Collapses duplicate primary & lumber lines across phases:
     *  - Distinct lumber sizes (2x4 vs 2x8 vs 2x12) stay separate.
     *  - Drywall phase NEVER re-bills framing lumber/studs when framing phase bills them.
     *  - Generic framing lumber is removed when named studs/plates exist.
     *  - Genuine split quantities across two non-drywall phases merge into the owner phase
     *    with explicit audit basis rather than silently dropping quantity.
     */
    internal fun collapseDuplicatePrimariesAcrossPhases(
        lines: List<EstimateLineEntity>
    ): Triple<List<EstimateLineEntity>, List<String>, List<String>> {
        val result = lines.toMutableList()
        val warnings = mutableListOf<String>()
        val collapsed = mutableListOf<String>()
        val toRemove = mutableSetOf<Int>()

        val hasNamedLumber = result.any { line ->
            !line.unit.equals("HRS", ignoreCase = true) &&
                canonicalPrimaryFamily(line.description)?.let { it.startsWith("lumber_stud_") || it.startsWith("lumber_plate_") } == true
        }

        // 1. Remove generic framing lumber whenever named studs/plates exist (unless basis explains distinct use)
        if (hasNamedLumber) {
            for (i in result.indices) {
                val l = result[i]
                if (l.unit.equals("HRS", ignoreCase = true)) continue
                val fam = canonicalPrimaryFamily(l.description)
                if (fam == "lumber_generic" && !l.basis.contains("distinct", ignoreCase = true)) {
                    toRemove.add(i)
                    collapsed.add("${l.description} [${l.phase}] removed (covered by named studs/plates)")
                }
            }
        }

        // 2. Group remaining lines by canonical primary family across phases
        val indicesByFamily = linkedMapOf<String, MutableList<Int>>()
        for (i in result.indices) {
            if (i in toRemove) continue
            val l = result[i]
            if (l.unit.equals("HRS", ignoreCase = true)) continue
            val fam = canonicalPrimaryFamily(l.description) ?: continue
            if (fam == "lumber_generic") continue
            indicesByFamily.getOrPut(fam) { mutableListOf() }.add(i)
        }

        for ((fam, idxs) in indicesByFamily) {
            if (idxs.size <= 1) continue

            // Owner phase preference: framing owns lumber_*; flooring owns primary_lvp; etc.
            val ownerIdx = idxs.firstOrNull { idx ->
                val p = result[idx].phase.lowercase()
                when {
                    fam.startsWith("lumber_") -> p == Phases.FRAMING || p.contains("fram")
                    fam == "primary_lvp" -> p == Phases.FLOORING || p.contains("floor")
                    fam == "primary_trim" -> p == Phases.FINISH_CARPENTRY || p.contains("trim")
                    fam == "primary_door" -> p == Phases.WINDOWS_DOORS || p.contains("door")
                    else -> false
                }
            } ?: idxs.first()

            var owner = result[ownerIdx]
            for (idx in idxs) {
                if (idx == ownerIdx || idx in toRemove) continue
                val dup = result[idx]
                // Only collapse/merge ACROSS different phases — same-phase distinct lengths/boards are already consolidated per phase
                if (dup.phase.equals(owner.phase, ignoreCase = true)) continue
                // Never merge if basis explicitly explains distinct assembly/location use
                if (dup.basis.contains("separate", ignoreCase = true) || dup.basis.contains("distinct", ignoreCase = true)) {
                    continue
                }
                val dupPhaseLower = dup.phase.lowercase()
                val isDrywallRebillingFraming = fam.startsWith("lumber_") &&
                    (dupPhaseLower == Phases.DRYWALL || dupPhaseLower.contains("drywall"))
                val sameUnit = CostBookMatcher.canonicalUnit(owner.unit) == CostBookMatcher.canonicalUnit(dup.unit)

                if (isDrywallRebillingFraming || Math.abs(owner.qty - dup.qty) < 0.01 || !sameUnit) {
                    // Duplicate re-billing -> drop duplicate, keep owner
                    toRemove.add(idx)
                    val note = "Collapsed duplicate ${dup.description} from ${Phases.display(dup.phase)} into ${Phases.display(owner.phase)}"
                    collapsed.add(note)
                    warnings.add(note)
                    val updatedBasis = listOf(owner.basis, "Collapsed duplicate from ${Phases.display(dup.phase)}")
                        .filter { it.isNotBlank() }.joinToString("; ")
                    owner = owner.copy(basis = updatedBasis)
                    result[ownerIdx] = owner
                } else {
                    // Genuine split quantity across phases -> merge quantities into owner phase with audit basis
                    val mergedQty = Money.round(owner.qty + dup.qty)
                    val mergedTotal = if (owner.owned || owner.excludeFromTotal) 0.0 else Money.round(mergedQty * owner.materialUnitCost * (1.0 + owner.wastePct))
                    val updatedBasis = listOf(owner.basis, "Merged split qty (+${dup.qty} ${dup.unit}) from ${Phases.display(dup.phase)}")
                        .filter { it.isNotBlank() }.joinToString("; ")
                    owner = owner.copy(qty = mergedQty, materialTotal = mergedTotal, basis = updatedBasis)
                    result[ownerIdx] = owner
                    toRemove.add(idx)
                    val note = "Merged split ${dup.description} (${dup.qty} ${dup.unit}) from ${Phases.display(dup.phase)} into ${Phases.display(owner.phase)}"
                    collapsed.add(note)
                    warnings.add(note)
                }
            }
        }

        val cleaned = result.filterIndexed { idx, _ -> idx !in toRemove }
        return Triple(cleaned, warnings, collapsed)
    }

    /**
     * Replaces generic primary lines ("Materials and supplies", etc.) with brief-named
     * primaries when known, and flags any generic allowance exceeding the $50 incidental cap.
     */
    internal fun sanitizeGenericPrimaryLines(
        lines: List<EstimateLineEntity>,
        requiredPrimaries: List<RequiredPrimary>
    ): Pair<List<EstimateLineEntity>, List<String>> {
        val warnings = mutableListOf<String>()
        val out = mutableListOf<EstimateLineEntity>()

        for (line in lines) {
            if (line.unit.equals("HRS", ignoreCase = true) || !isGenericLine(line.description)) {
                out.add(line)
                continue
            }

            // Try to map this generic line to an uncovered brief-named primary in the same phase (or matching unit)
            val matchingPrimary = requiredPrimaries.firstOrNull { req ->
                !req.isExcluded && !req.isReused &&
                    (req.expectedPhase.equals(line.phase, ignoreCase = true) ||
                        CostBookMatcher.canonicalUnit(req.unit) == CostBookMatcher.canonicalUnit(line.unit))
            }

            if (matchingPrimary != null) {
                val alreadyHasNamed = lines.any { other ->
                    other.id != line.id && !other.unit.equals("HRS", ignoreCase = true) &&
                        !isGenericLine(other.description) && lineCoversPrimary(other, matchingPrimary)
                }
                if (alreadyHasNamed) {
                    warnings.add("Removed generic line '${line.description}' (already covered by named ${matchingPrimary.displayName}).")
                    continue
                }
                val renamedDesc = if (matchingPrimary.isCustomerSupplied) {
                    "${matchingPrimary.displayName} - Customer supplied"
                } else {
                    matchingPrimary.displayName
                }
                val unitCost = if (matchingPrimary.isCustomerSupplied) 0.0 else line.materialUnitCost
                val matTotal = if (matchingPrimary.isCustomerSupplied) 0.0 else Money.round(line.qty * unitCost * (1.0 + line.wastePct))
                out.add(
                    line.copy(
                        description = renamedDesc,
                        materialUnitCost = unitCost,
                        materialTotal = matTotal,
                        priceUnverified = !matchingPrimary.isCustomerSupplied,
                        basis = listOf(line.basis, "Named from brief primary (replaced generic line — confirm unit price)")
                            .filter { it.isNotBlank() }.joinToString("; ")
                    )
                )
            } else if (line.materialTotal > ScopeCostCalculator.GENERIC_ALLOWANCE_CAP) {
                warnings.add("Generic line '${line.description}' (${Money.fmt(line.materialTotal)}) exceeds ${Money.fmt(ScopeCostCalculator.GENERIC_ALLOWANCE_CAP)} incidental cap — replace with named material lines.")
                out.add(
                    line.copy(
                        priceUnverified = true,
                        basis = listOf(line.basis, "Flagged: generic allowance exceeds $50 incidental cap")
                            .filter { it.isNotBlank() }.joinToString("; ")
                    )
                )
            } else {
                out.add(line)
            }
        }

        return out to warnings
    }

    internal fun lineCoversPrimary(line: EstimateLineEntity, req: RequiredPrimary): Boolean {
        if (line.unit.equals("HRS", ignoreCase = true)) return false
        if (isGenericLine(line.description)) return false
        val d = line.description.lowercase()
        // Rough-opening / framing / install-task wording NEVER counts as door material coverage
        val isRoughOpeningOnly = d.contains("rough opening") || d.contains("jack stud") || d.contains("king stud")
        return when (req.category) {
            "flooring" -> d.contains("lvp") || d.contains("vinyl plank") || d.contains("flooring") ||
                d.contains("tile") || d.contains("hardwood") || d.contains("laminate")
            "door" -> !isRoughOpeningOnly && !d.contains("shower door") && !d.contains("glass door") &&
                !d.contains("stop") && !d.contains("sweep") && !d.contains("hinge") &&
                (d.contains("door") || d.contains("pre-hung") || d.contains("prehung"))
            "window" -> d.contains("window") && !d.contains("trim") && !d.contains("casing") && !d.contains("caulk")
            "trim" -> (d.contains("baseboard") || d.contains("casing") || d.contains("molding") ||
                d.contains("moulding") || (d.contains("trim") && !d.contains("trim kit") && !d.contains("shower"))) &&
                !d.contains("nail") && !d.contains("caulk")
            "vanity" -> d.contains("vanity")
            "sink" -> d.contains("sink")
            "shower" -> d.contains("shower") && (d.contains("stall") || d.contains("pan") || d.contains("base") || d.contains("enclosure") || d.contains("unit"))
            "toilet" -> d.contains("toilet")
            else -> d.contains(req.category)
        }
    }

    fun reconcile(
        approvedScope: ScopeWorkflow,
        lines: List<EstimateLineEntity>,
        brief: String = "",
        answerEffects: AnswerEffects = AnswerEffects()
    ): ReconciliationResult {
        val effectiveBrief = brief.ifBlank { approvedScope.brief }
        val activePhases = approvedScope.phases.filter { it.isIncluded && it.items.any { t -> t.isIncluded } }
        val approvedPhaseIds = activePhases.map { it.id.lowercase() }.toSet()

        val warnings = mutableListOf<String>()
        val gaps = mutableListOf<String>()
        val removedOrphans = mutableListOf<String>()
        val missingPrimaries = mutableListOf<String>()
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

        // 2. Cross-phase duplicate primary & lumber collapse
        val (dedupedLines, dupWarnings, collapsedDups) = collapseDuplicatePrimariesAcrossPhases(kept)
        warnings.addAll(dupWarnings)

        // 3. Extract brief-named required primaries & sanitize generic primary lines
        val requiredPrimaries = extractRequiredPrimaries(effectiveBrief, approvedScope, answerEffects)
        val (namedLines, genericWarnings) = sanitizeGenericPrimaryLines(dedupedLines, requiredPrimaries)
        warnings.addAll(genericWarnings)
        val finalLines = namedLines.toMutableList()
        val estimateId = finalLines.firstOrNull()?.estimateId ?: "est"

        // 4. Verify brief-named primary coverage (add named unverified allowance line + gap if missing)
        for (req in requiredPrimaries) {
            if (req.isExcluded || req.isReused) continue
            val covered = finalLines.any { lineCoversPrimary(it, req) }
            if (!covered) {
                missingPrimaries.add(req.displayName)
                val targetPhase = activePhases.firstOrNull { it.id.equals(req.expectedPhase, ignoreCase = true) }?.id
                    ?: activePhases.firstOrNull { !it.id.contains("demo") && !it.id.contains("clean") }?.id
                    ?: req.expectedPhase
                val desc = if (req.isCustomerSupplied) {
                    "${req.displayName} - Customer supplied"
                } else {
                    req.displayName
                }
                val qty = if (req.qtyKnown && req.qty > 0.0) req.qty else 1.0
                finalLines.add(
                    EstimateLineEntity(
                        id = UUID.randomUUID().toString(),
                        estimateId = estimateId,
                        phase = targetPhase,
                        trade = targetPhase,
                        description = desc,
                        qty = qty,
                        unit = req.unit,
                        materialUnitCost = 0.0,
                        laborUnitCost = 0.0,
                        wastePct = 0.0,
                        materialTotal = 0.0,
                        laborTotal = 0.0,
                        source = if (req.isCustomerSupplied) LineSource.BRIEF else LineSource.MODEL,
                        confidence = 0.30,
                        sortOrder = finalLines.size,
                        needsMeasurement = !req.isCustomerSupplied,
                        priceUnverified = !req.isCustomerSupplied,
                        basis = if (req.isCustomerSupplied) "Customer supplied primary from brief ($0)" else "Missing from takeoff — confirm price"
                    )
                )
                if (!req.isCustomerSupplied) {
                    gaps.add("Missing primary material: ${req.displayName} (named in brief — confirm price/qty before approval)")
                    warnings.add("Missing primary material: ${req.displayName} — added unverified allowance line; confirm price before approval.")
                }
            }
        }

        // 5. Primary install phase / labour coverage for remove-and-replace briefs
        for (req in requiredPrimaries.filter { it.isRemoveAndReplace && !it.isExcluded && !it.isReused }) {
            val installLaborExists = finalLines.any { l ->
                val isLabor = l.unit.equals("HRS", ignoreCase = true) || (l.laborTotal > 0.0 && l.materialTotal == 0.0)
                val p = l.phase.lowercase()
                isLabor && l.laborTotal > 0.0 && !p.contains("demo") && !p.contains("clean") && !p.contains("site_prep") &&
                    (p == req.expectedPhase || p.contains(req.category) ||
                        (req.category == "flooring" && p.contains("floor")) ||
                        (req.category in setOf("vanity", "sink", "shower", "toilet") && (p == Phases.FIXTURES || p == Phases.PLUMBING)))
            }
            if (!installLaborExists) {
                gaps.add("Missing install labour for ${req.displayName} — brief specifies remove & replace.")
                warnings.add("Missing explicit install phase/labour for ${req.displayName}.")
            }
        }

        // 6. Check every approved phase has coverage (labour or materials)
        val linesByPhase = finalLines.groupBy { it.phase.lowercase() }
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

        // 7. Surface uncertainty visibility (unverified prices, allowances, needs measurement)
        val unverifiedCount = finalLines.count { it.priceUnverified && !it.owned && !it.excludeFromTotal && it.materialTotal > 0.0 }
        if (unverifiedCount > 0) {
            warnings.add("$unverifiedCount material line(s) use unverified placeholder/catalog prices — confirm against receipts.")
        }
        val unmeasuredLines = finalLines.filter { it.needsMeasurement }
        unmeasuredLines.forEach { l ->
            gaps.add("Needs measurement: ${l.description} (${l.basis.ifBlank { "quantity/unit missing" }})")
        }

        return ReconciliationResult(
            lines = finalLines,
            warnings = warnings.distinct(),
            gaps = gaps.distinct(),
            removedOrphans = removedOrphans,
            missingPrimaries = missingPrimaries.distinct(),
            collapsedDuplicates = collapsedDups.distinct()
        )
    }
}
