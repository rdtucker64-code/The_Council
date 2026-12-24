package com.dmgallery.campfire.estimator

/**
 * CONSTRUCTION RELATION TABLES (BILL OF MATERIALS BINDINGS)
 * ─────────────────────────────────────────────────────────────────────────────
 * Binds incidental, fastener, adhesive, fitting, and finishing items directly
 * to trigger items in a 1-hop deterministic relationship.
 *
 * Prevents LLM hallucination and unbounded recursion:
 * - Studs & framing require nails and anchors.
 * - Joists require joist hangers and hanger nails.
 * - Rafters require hurricane ties.
 * - Drywall requires screws, mud, tape, and sandpaper.
 * - Drains require PVC pipe, P-traps, primer & solvent cement.
 * - Receptacles/switches require wall plates, boxes, and wire nuts.
 * - Painting requires tape, roller covers, brushes, and drop cloths.
 */
/**
 * WHOLE-PACKAGE BILLING (Round Five, Fix 2)
 * Consumption formulas estimate what the job USES; Ryan BUYS whole retail packages. [finalize] rounds
 * consumption up to the cheapest set of at most [MAX_PACKS] retail packages and names the package on the
 * line ("3-1/2 in. 16d framing nails — 1 lb box"). Waste is part of consumption, never a fractional
 * surcharge on a whole package, so wastePct is zeroed.
 */
object PackageSizing {
    data class Option(val size: Double, val label: String, val packagePrice: Double? = null)

    const val MAX_PACKS = 4

    private val KINDS: Map<String, List<Option>> = mapOf(
        "nails_lbs" to listOf(Option(1.0, "1 lb box"), Option(5.0, "5 lb box"), Option(30.0, "30 lb box"), Option(50.0, "50 lb box")),
        "screws_lbs" to listOf(Option(1.0, "1 lb box"), Option(5.0, "5 lb box"), Option(25.0, "25 lb box")),
        // Small-package prices are UNVERIFIED placeholders until Ryan corrects them from receipts (cost book).
        "compound_gal" to listOf(
            Option(0.25, "1 qt tub", 9.00),
            Option(1.0, "1 gal tub", 14.00),
            Option(4.5, "4.5 gal bucket", 19.50)
        )
    )

    fun finalize(line: CalcLine): CalcLine {
        val kind = line.packageKind ?: return line
        val options = KINDS[kind] ?: return line.copy(packageKind = null)
        val need = (line.qty * (1.0 + line.wastePct)).coerceAtLeast(0.0)
        if (need <= 0.0) return line.copy(packageKind = null)

        fun packs(o: Option): Double = Math.max(1.0, Math.ceil(need / o.size - 1e-9))
        fun cost(o: Option): Double {
            val p = packs(o)
            return if (o.packagePrice != null) p * o.packagePrice else p * o.size * line.materialUnitCost
        }

        val candidates = options.filter { packs(it) <= MAX_PACKS }.ifEmpty { listOf(options.last()) }
        val best = candidates.minWithOrNull(
            compareBy<Option> { Math.round(cost(it) * 100.0) }.thenByDescending { it.size }
        ) ?: options.last()
        val p = packs(best)
        val label = if (p > 1.0) "${best.label} (x${p.toInt()})" else best.label
        val base = line.description.substringBefore(" — ")
        return if (best.packagePrice != null) {
            line.copy(
                description = "$base — $label",
                qty = p,
                unit = "ea",
                materialUnitCost = best.packagePrice,
                wastePct = 0.0,
                packageKind = null
            )
        } else {
            line.copy(
                description = "$base — $label",
                qty = p * best.size,
                wastePct = 0.0,
                packageKind = null
            )
        }
    }
}

object TradeRelations {

    data class RelationalItem(
        val description: String,
        val unit: String,
        val defaultPrice: Double,
        val phase: String,
        val trade: String,
        val computeQty: (parentQty: Double) -> Double
    )

    /**
     * Inspects a primary item's description, trade, and quantity, and returns
     * all deterministic incidental items that must accompany it.
     */
    fun findIncidentalItems(
        parentDesc: String,
        parentPhase: String,
        parentQty: Double,
        parentUnit: String,
        answerEffects: AnswerEffects = AnswerEffects()
    ): List<CalcLine> {
        val descLower = parentDesc.lowercase()
        val phaseLower = parentPhase.lowercase()
        val unitLower = parentUnit.lowercase().trim()
        if (phaseLower == Phases.CLEANUP || phaseLower.contains("cleanup") ||
            descLower.contains("cleanup") || descLower.contains("walkthrough")
        ) {
            return emptyList()
        }
        val out = mutableListOf<CalcLine>()

        // ── 1. FRAMING RELATIONS ─────────────────────────────────────────────
        val isNonFramingStudMention = !phaseLower.contains("fram") && (
            descLower.contains("to stud") || descLower.contains("to the stud") ||
                descLower.contains("bare stud") || descLower.contains("inspect stud") ||
                descLower.contains("check stud") || descLower.contains("shower") ||
                descLower.contains("enclosure") || descLower.contains("demo") ||
                descLower.contains("remove") || descLower.contains("drywall")
            )
        if (!isNonFramingStudMention && (phaseLower == Phases.FRAMING || phaseLower.contains("fram") || descLower.contains("fram") || descLower.contains("stud"))) {
            // Studs / Wall framing -> 16d nails (unit-aware; repair/blocking/lot tasks get repair-scale 1 lb)
            if (descLower.contains("stud") || descLower.contains("wall framing") || descLower.contains("partition") || descLower.contains("blocking") || descLower.contains("backing")) {
                val isRepairScale = descLower.contains("blocking") || descLower.contains("backing") ||
                    descLower.contains("repair") || descLower.contains("patch") || descLower.contains("niche")
                val nailLbs = when {
                    unitLower in setOf("lf", "lnft", "ft", "linear ft") -> Math.max(0.5, parentQty * 0.25)
                    unitLower in setOf("ea", "pc", "pcs", "stud", "studs") -> Math.max(0.5, parentQty * 0.15)
                    unitLower in setOf("sqft", "sq ft", "sf") -> Math.max(0.5, parentQty / 32.0)
                    isRepairScale -> 0.5
                    else -> 0.5
                }
                out += CalcLine(
                    phase = Phases.FRAMING,
                    trade = "carpenter",
                    description = "3-1/2 in. 16d framing nails",
                    packageKind = "nails_lbs",
                    qty = nailLbs,
                    unit = "lbs",
                    materialUnitCost = 3.25,
                    laborUnitCost = 0.0,
                    wastePct = 0.05,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }

            // Bottom plate / sill plate -> concrete anchor bolts or Tapcons
            if (descLower.contains("plate") || descLower.contains("sill") || descLower.contains("sole plate")) {
                val anchorCount = when {
                    unitLower in setOf("lf", "lnft", "ft", "linear ft") -> Math.max(4.0, Math.ceil(parentQty / 4.0))
                    unitLower in setOf("ea", "pc", "pcs") -> Math.max(2.0, Math.ceil(parentQty * 2.0))
                    else -> 4.0
                }
                out += CalcLine(
                    phase = Phases.FRAMING,
                    trade = "carpenter",
                    description = "1/2 in. x 7 in. wedge anchor bolts / Tapcon concrete screws",
                    qty = anchorCount,
                    unit = "ea",
                    materialUnitCost = 2.15,
                    laborUnitCost = 0.0,
                    wastePct = 0.05,
                    confidence = 0.90,
                    source = LineSource.CALCULATOR
                )
            }

            // Joists -> Joist hangers + hanger nails
            if (descLower.contains("joist") && !descLower.contains("hanger")) {
                val hangerCount = when {
                    unitLower in setOf("ea", "pc", "pcs") -> Math.max(2.0, Math.ceil(parentQty * 2.0))
                    unitLower in setOf("lf", "lnft", "ft", "linear ft") -> Math.max(2.0, Math.ceil(parentQty / 10.0) * 2.0)
                    unitLower in setOf("sqft", "sq ft", "sf") -> Math.max(2.0, Math.ceil(parentQty / 16.0) * 2.0)
                    else -> 2.0
                }
                out += CalcLine(
                    phase = Phases.FRAMING,
                    trade = "carpenter",
                    description = "Simpson Strong-Tie joist hangers (2x8 / 2x10 galvanized)",
                    qty = hangerCount,
                    unit = "ea",
                    materialUnitCost = 2.45,
                    laborUnitCost = 0.0,
                    wastePct = 0.05,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
                val nailCount = Math.max(0.5, hangerCount * 0.15)
                out += CalcLine(
                    phase = Phases.FRAMING,
                    trade = "carpenter",
                    description = "10d 1-1/2 in. structural connector joist hanger nails",
                    packageKind = "nails_lbs",
                    qty = nailCount,
                    unit = "lbs",
                    materialUnitCost = 4.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.05,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }

            // Rafters / Trusses -> Hurricane ties + connector nails
            if ((descLower.contains("rafter") || descLower.contains("truss")) && !descLower.contains("tie")) {
                val tieCount = when {
                    unitLower in setOf("ea", "pc", "pcs") -> Math.max(2.0, Math.ceil(parentQty))
                    unitLower in setOf("lf", "lnft", "ft", "linear ft") -> Math.max(2.0, Math.ceil(parentQty / 2.0))
                    unitLower in setOf("sqft", "sq ft", "sf") -> Math.max(2.0, Math.ceil(parentQty / 16.0))
                    else -> 2.0
                }
                out += CalcLine(
                    phase = Phases.FRAMING,
                    trade = "carpenter",
                    description = "Simpson Strong-Tie hurricane ties (H2.5A galvanized)",
                    qty = tieCount,
                    unit = "ea",
                    materialUnitCost = 1.65,
                    laborUnitCost = 0.0,
                    wastePct = 0.05,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
                val nails = Math.max(0.5, tieCount * 0.10)
                out += CalcLine(
                    phase = Phases.FRAMING,
                    trade = "carpenter",
                    description = "8d 1-1/2 in. structural connector nails",
                    packageKind = "nails_lbs",
                    qty = nails,
                    unit = "lbs",
                    materialUnitCost = 4.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.05,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }

            // Sheathing / OSB / Subfloor -> 8d nails + adhesive (unit-aware sheet count)
            if (descLower.contains("sheathing") || descLower.contains("osb") || descLower.contains("subfloor") || descLower.contains("plywood")) {
                val sheets = when {
                    unitLower in setOf("sheet", "sheets", "panel", "panels", "ea") -> parentQty.coerceAtLeast(1.0)
                    unitLower in setOf("sqft", "sq ft", "sf") -> Math.max(1.0, Math.ceil(parentQty / 32.0))
                    else -> 1.0
                }
                val nailLbs = Math.max(0.5, sheets * 0.35)
                out += CalcLine(
                    phase = Phases.FRAMING,
                    trade = "carpenter",
                    description = "8d ring-shank common sheathing nails",
                    packageKind = "nails_lbs",
                    qty = nailLbs,
                    unit = "lbs",
                    materialUnitCost = 3.25,
                    laborUnitCost = 0.0,
                    wastePct = 0.05,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
                val adhesiveTubes = Math.max(1.0, Math.ceil(sheets * 0.30))
                out += CalcLine(
                    phase = Phases.FRAMING,
                    trade = "carpenter",
                    description = "Heavy-duty subfloor and construction adhesive (28 oz tube)",
                    qty = adhesiveTubes,
                    unit = "ea",
                    materialUnitCost = 9.85,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.90,
                    source = LineSource.CALCULATOR
                )
            }
        }

        // ── 2. DRYWALL RELATIONS ─────────────────────────────────────────────
        if (phaseLower == Phases.DRYWALL || phaseLower.contains("drywall") || descLower.contains("drywall") || descLower.contains("sheetrock")) {
            if (descLower.contains("sheet") || descLower.contains("panel") || descLower.contains("board") || unitLower in setOf("sheet", "sheets") || descLower.contains("drywall")) {
                val sheets = when {
                    unitLower in setOf("sheet", "sheets") -> parentQty.coerceAtLeast(1.0)
                    unitLower in setOf("sqft", "sq ft", "sf") -> Math.max(1.0, Math.ceil(parentQty / 32.0))
                    else -> 1.0
                }
                
                // Screws
                val screwLbs = Math.max(0.3, sheets * 0.30)
                out += CalcLine(
                    phase = Phases.DRYWALL,
                    trade = "drywall",
                    description = "1-1/4 in. coarse-thread drywall screws",
                    packageKind = "screws_lbs",
                    qty = screwLbs,
                    unit = "lbs",
                    materialUnitCost = 4.25,
                    laborUnitCost = 0.0,
                    wastePct = 0.05,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )

                // Joint tape
                val tapeRolls = Math.max(1.0, Math.ceil(sheets / 10.0))
                out += CalcLine(
                    phase = Phases.DRYWALL,
                    trade = "drywall",
                    description = "Paper drywall joint tape (250 ft roll)",
                    qty = tapeRolls,
                    unit = "roll",
                    materialUnitCost = 4.95,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )

                // All-purpose joint compound (mud)
                // Joint compound: consumption in GALLONS; a one-sheet patch needs about a quart
                val mudGallons = if (sheets <= 1.0) 0.25 else sheets * 0.375
                out += CalcLine(
                    phase = Phases.DRYWALL,
                    trade = "drywall",
                    description = "All-purpose joint compound",
                    packageKind = "compound_gal",
                    qty = mudGallons,
                    unit = "gal",
                    materialUnitCost = 19.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )

                // Sanding sponges / sandpaper
                val sandingSponges = Math.max(1.0, Math.ceil(sheets / 6.0))
                out += CalcLine(
                    phase = Phases.DRYWALL,
                    trade = "drywall",
                    description = "Drywall dual-grit sanding sponges (medium / fine)",
                    qty = sandingSponges,
                    unit = "ea",
                    materialUnitCost = 3.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }
        }

        // ── 3. PLUMBING RELATIONS ────────────────────────────────────────────
        if (parentPhase.equals(Phases.PLUMBING, ignoreCase = true) || descLower.contains("plumb") || descLower.contains("drain")) {
            // Drain / Waste / Relocation
            if (descLower.contains("drain") || descLower.contains("waste") || descLower.contains("pvc")) {
                out += CalcLine(
                    phase = Phases.PLUMBING,
                    trade = "plumber",
                    description = "2 in. PVC P-trap with cleanout union",
                    qty = 1.0,
                    unit = "ea",
                    materialUnitCost = 7.25,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
                out += CalcLine(
                    phase = Phases.PLUMBING,
                    trade = "plumber",
                    description = "2 in. PVC DWV fittings pack (elbows, 45s, sanitary tee, couplings)",
                    qty = 1.0,
                    unit = "lot",
                    materialUnitCost = 18.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
                out += CalcLine(
                    phase = Phases.PLUMBING,
                    trade = "plumber",
                    description = "PVC purple primer and medium solvent cement combo pack (8 oz)",
                    qty = 1.0,
                    unit = "ea",
                    materialUnitCost = 14.25,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
                out += CalcLine(
                    phase = Phases.PLUMBING,
                    trade = "plumber",
                    description = "Pipe suspension J-hooks and galvanized hanger straps",
                    qty = 1.0,
                    unit = "lot",
                    materialUnitCost = 8.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }

            // Supply lines / Valves
            val isReusedSupplyOrValve = descLower.contains("reuse") || descLower.contains("keep") ||
                descLower.contains("existing") || descLower.contains("salvage") ||
                answerEffects.flags["keep_valve"] == true || answerEffects.flags["reuse_supply_lines"] == true

            if ((descLower.contains("supply") || descLower.contains("pex") || descLower.contains("valve") || descLower.contains("rough-in")) && !isReusedSupplyOrValve) {
                out += CalcLine(
                    phase = Phases.PLUMBING,
                    trade = "plumber",
                    description = "1/2 in. brass quarter-turn ball shutoff valves",
                    qty = 2.0,
                    unit = "ea",
                    materialUnitCost = 11.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
                out += CalcLine(
                    phase = Phases.PLUMBING,
                    trade = "plumber",
                    description = "1/2 in. PEX crimp rings & brass elbow fittings pack",
                    qty = 1.0,
                    unit = "lot",
                    materialUnitCost = 16.00,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }
            if (descLower.contains("supply") || descLower.contains("pex") || descLower.contains("valve") || descLower.contains("rough-in")) {
                out += CalcLine(
                    phase = Phases.PLUMBING,
                    trade = "plumber",
                    description = "PTFE thread seal tape (Teflon tape)",
                    qty = 1.0,
                    unit = "ea",
                    materialUnitCost = 2.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }
        }

        // ── 4. ELECTRICAL RELATIONS ──────────────────────────────────────────
        if (parentPhase.equals(Phases.ELECTRICAL, ignoreCase = true) || descLower.contains("electr") || descLower.contains("outlet")) {
            // Receptacles / Outlets -> faceplates + boxes + wire nuts
            if (descLower.contains("outlet") || descLower.contains("receptacle")) {
                val count = Math.max(1.0, parentQty)
                out += CalcLine(
                    phase = Phases.ELECTRICAL,
                    trade = "electrician",
                    description = "Duplex / decorator unbreakable wall faceplates (white)",
                    qty = count,
                    unit = "ea",
                    materialUnitCost = 1.25,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
                out += CalcLine(
                    phase = Phases.ELECTRICAL,
                    trade = "electrician",
                    description = "Single-gang electrical box (18 cu. in. new/old work)",
                    qty = count,
                    unit = "ea",
                    materialUnitCost = 1.85,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
                out += CalcLine(
                    phase = Phases.ELECTRICAL,
                    trade = "electrician",
                    description = "Assorted wire nuts & grounding pig-tail screws pack",
                    qty = 1.0,
                    unit = "lot",
                    materialUnitCost = 6.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }

            // Switches -> faceplates + switch boxes
            if (descLower.contains("switch")) {
                val count = Math.max(1.0, parentQty)
                out += CalcLine(
                    phase = Phases.ELECTRICAL,
                    trade = "electrician",
                    description = "Single-pole toggle / rocker switch wall faceplates (white)",
                    qty = count,
                    unit = "ea",
                    materialUnitCost = 1.25,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
                out += CalcLine(
                    phase = Phases.ELECTRICAL,
                    trade = "electrician",
                    description = "Single-gang electrical switch box",
                    qty = count,
                    unit = "ea",
                    materialUnitCost = 1.85,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }
        }

        // ── 5. PAINTING RELATIONS ────────────────────────────────────────────
        val isPaintExcludedOrNegated = Regex("""\bno\s+paint(?:ing)?\b""").containsMatchIn(descLower) ||
            Phases.PAINT in answerEffects.excludePhases
        if (!isPaintExcludedOrNegated && (parentPhase.equals(Phases.PAINT, ignoreCase = true) || descLower.contains("paint"))) {
            if (descLower.contains("wall") || descLower.contains("ceiling") || descLower.contains("interior") || descLower.contains("paint")) {
                val sqft = if (parentUnit.equals("sqft", ignoreCase = true)) parentQty else 0.0 // unknown area => exactly 1 of each pack
                val tapeRolls = Math.max(1.0, Math.ceil(sqft / 150.0))
                out += CalcLine(
                    phase = Phases.PAINT,
                    trade = "painter",
                    description = "1.88 in. blue multi-surface painter's masking tape (60 yd roll)",
                    qty = tapeRolls,
                    unit = "roll",
                    materialUnitCost = 7.95,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
                val rollers = Math.max(1.0, Math.ceil(sqft / 300.0))
                out += CalcLine(
                    phase = Phases.PAINT,
                    trade = "painter",
                    description = "9 in. x 3/8 in. microfiber paint roller cover sleeves (3-pack)",
                    qty = rollers,
                    unit = "pack",
                    materialUnitCost = 11.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
                out += CalcLine(
                    phase = Phases.PAINT,
                    trade = "painter",
                    description = "2.5 in. angled sash synthetic trim paintbrush",
                    qty = 1.0,
                    unit = "ea",
                    materialUnitCost = 12.00,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }

            // Touch-up patch & paint along trim line after trim removal
            if (answerEffects.flags["trim_wall_touchup"] == true || descLower.contains("wall patch along trim") || descLower.contains("trim line touchup")) {
                out += CalcLine(
                    phase = Phases.PAINT,
                    trade = "painter",
                    description = "Drywall Spackle & Hole Patch Compound (32 oz tub)",
                    qty = 1.0,
                    unit = "ea",
                    materialUnitCost = 7.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
                out += CalcLine(
                    phase = Phases.PAINT,
                    trade = "painter",
                    description = "1 Qt. Interior Wall Touch-Up Paint to Match",
                    qty = 1.0,
                    unit = "can",
                    materialUnitCost = 18.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }
        }

        // ── 5B. FINISH CARPENTRY & TRIM RELATIONS ─────────────────────────────
        // Strictly protect against Paint leaking into finish fasteners: paint tasks or painting phase must never trigger brad nails
        val isPaintPhaseOrAction = parentPhase.equals(Phases.PAINT, ignoreCase = true) ||
            parentPhase.contains("paint") ||
            descLower.startsWith("paint") ||
            descLower.contains("paint roller") ||
            descLower.contains("brush") ||
            descLower.contains("masking tape") ||
            (descLower.contains("paint") && !descLower.contains("nail") && !descLower.contains("install"))

        val isLandscapingTrim = listOf("bush", "shrub", "hedge", "tree", "branch", "lawn", "grass", "weed", "yard", "garden", "landscap", "foliage", "prune", "clipping")
            .any { descLower.contains(it) || parentPhase.lowercase().contains(it) }

        val isExteriorOrSiding = parentPhase.equals(Phases.SIDING, ignoreCase = true) ||
            parentPhase.lowercase().contains("siding") ||
            parentPhase.lowercase().contains("exterior") ||
            parentPhase.equals(Phases.ROOFING, ignoreCase = true) ||
            parentPhase.lowercase().contains("roof") ||
            listOf(
                "siding", "j-channel", "j channel", "corner trim", "corner post",
                "starter strip", "fascia", "soffit", "drip edge", "exterior",
                "clapboard", "hardie", "vinyl", "fiber cement", "housewrap", "tyvek", "flashing"
            ).any { descLower.contains(it) }

        // Require a real finish-carpentry/trim signal beyond bare "trim" alone
        val hasTrimInstallOrFinishSignal = descLower.contains("baseboard") ||
            descLower.contains("molding") ||
            descLower.contains("moulding") ||
            descLower.contains("casing") ||
            descLower.contains("crown") ||
            descLower.contains("wainscot") ||
            (Regex("""\btrim\b""").containsMatchIn(descLower) && !descLower.contains("trimming") &&
                listOf("install", "reinstall", "fasten", "nail", "miter", "replace", "wood", "mdf", "sand", "paint", "stain", "caulk", "finish")
                    .any { descLower.contains(it) })

        val isTrimOrCarpentry = !isLandscapingTrim && !isExteriorOrSiding && (
            parentPhase.equals(Phases.FINISH_CARPENTRY, ignoreCase = true) ||
            parentPhase.contains("finish_carpentry") ||
            (!isPaintPhaseOrAction && hasTrimInstallOrFinishSignal)
        )

        if (isTrimOrCarpentry && !isPaintPhaseOrAction) {
            val lf = if (parentUnit.equals("lf", ignoreCase = true)) parentQty else 80.0
            val isNoPaint = Regex("""\bno\s+paint(?:ing)?\b""").containsMatchIn(descLower) ||
                Phases.PAINT in answerEffects.excludePhases
            val isPrePrimedOrPrefinished = descLower.contains("primed") ||
                descLower.contains("pre-primed") ||
                descLower.contains("prefinished") ||
                descLower.contains("pre-finished")
            val needsSandingOrWoodFiller = !isNoPaint && (
                descLower.contains("sand") ||
                descLower.contains("unfinished") ||
                descLower.contains("raw wood") ||
                descLower.contains("stain") ||
                descLower.contains("repaint") ||
                descLower.contains("putty") ||
                descLower.contains("fill nail") ||
                (!isPrePrimedOrPrefinished && (descLower.contains("paint") || descLower.contains("finish coat")))
            )
            val needsCaulk = !isNoPaint || descLower.contains("caulk")

            val nailBoxes = Math.max(1.0, Math.ceil(lf / 150.0))
            out += CalcLine(
                phase = Phases.FINISH_CARPENTRY,
                trade = "carpenter",
                description = "18-gauge 2 in. galvanized finish brad nails (1,000 count box)",
                qty = nailBoxes,
                unit = "box",
                materialUnitCost = 12.50,
                laborUnitCost = 0.0,
                wastePct = 0.0,
                confidence = 0.95,
                source = LineSource.CALCULATOR
            )

            if (needsCaulk) {
                val caulkTubes = Math.max(1.0, Math.ceil(lf / 50.0))
                out += CalcLine(
                    phase = Phases.FINISH_CARPENTRY,
                    trade = "carpenter",
                    description = "Premium acrylic latex painter's caulk with silicone (10.1 oz tube)",
                    qty = caulkTubes,
                    unit = "ea",
                    materialUnitCost = 3.85,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }

            if (needsSandingOrWoodFiller) {
                out += CalcLine(
                    phase = Phases.FINISH_CARPENTRY,
                    trade = "carpenter",
                    description = "Interior water-based wood filler & spackling putty (8 oz tub)",
                    qty = 1.0,
                    unit = "ea",
                    materialUnitCost = 6.25,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )

                out += CalcLine(
                    phase = Phases.FINISH_CARPENTRY,
                    trade = "carpenter",
                    description = "Dual-grit sanding block and fine abrasive sheets",
                    qty = 1.0,
                    unit = "pack",
                    materialUnitCost = 4.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }

            if (!isNoPaint && (descLower.contains("paint") || descLower.contains("stain") || descLower.contains("finish coat") || descLower.contains("repainting"))) {
                val paintCans = Math.max(1.0, Math.ceil(lf / 120.0))
                out += CalcLine(
                    phase = Phases.FINISH_CARPENTRY,
                    trade = "painter",
                    description = "1 Qt. Semi-Gloss Enamel Trim Paint / Stain",
                    qty = paintCans,
                    unit = "can",
                    materialUnitCost = 24.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }
        }

        // ── 7. EXTERIOR SIDING FASTENERS ─────────────────────────────────────
        if ((parentPhase.equals(Phases.SIDING, ignoreCase = true) || parentPhase.lowercase().contains("siding")) &&
            (descLower.contains("siding panel") || (descLower.contains("siding") && !descLower.contains("fastener") && !descLower.contains("nail") && !descLower.contains("housewrap") && !descLower.contains("trim")))
        ) {
            val squares = when {
                parentUnit.equals("sq", ignoreCase = true) || parentUnit.equals("square", ignoreCase = true) -> parentQty.coerceAtLeast(1.0)
                parentUnit.equals("sqft", ignoreCase = true) -> Math.ceil(parentQty / 100.0).coerceAtLeast(1.0)
                else -> 1.0
            }
            val fastenerBoxes = Math.max(1.0, Math.ceil(squares / 5.0))
            out += CalcLine(
                phase = Phases.SIDING,
                trade = "carpenter",
                description = "Galvanized Siding Fasteners / Nails (box)",
                qty = fastenerBoxes,
                unit = "box",
                materialUnitCost = 65.00,
                laborUnitCost = 0.0,
                wastePct = 0.0,
                confidence = 0.90,
                source = LineSource.CALCULATOR
            )
        }

        // ── 6. FLOORING RELATIONS ────────────────────────────────────────────
        if (Phases.isFinishFlooring(parentPhase, parentDesc)) {
            val isSalvagedOrReused = descLower.contains("salvage") || descLower.contains("reinstall") || descLower.contains("reuse") || descLower.contains("keep") || descLower.contains("existing") || descLower.contains("repurpose") || descLower.contains("reinstalled")
            val noUnderlayment = answerEffects.flags["no_underlayment"] == true || answerEffects.raw["q_underlayment"] == "und_no"
            val noTransitions = answerEffects.flags["no_transitions"] == true || answerEffects.raw["q_transitions"] == "trans_no"
            val sqft = if (parentUnit.equals("sqft", ignoreCase = true)) parentQty else 200.0

            if (!isSalvagedOrReused) {
                if (!noUnderlayment) {
                    out += CalcLine(
                        phase = Phases.FLOORING,
                        trade = "carpenter",
                        description = "Acoustic vapor barrier flooring underlayment (100 sq ft roll)",
                        qty = Math.max(1.0, Math.ceil(sqft * 1.05 / 100.0)),
                        unit = "roll",
                        materialUnitCost = 35.00,
                        laborUnitCost = 0.0,
                        wastePct = 0.0,
                        confidence = 0.95,
                        source = LineSource.CALCULATOR
                    )
                }
                if (!noTransitions) {
                    out += CalcLine(
                        phase = Phases.FLOORING,
                        trade = "carpenter",
                        description = "Matching 4-in-1 multi-purpose transition molding / threshold (72 in.)",
                        qty = 2.0,
                        unit = "ea",
                        materialUnitCost = 28.50,
                        laborUnitCost = 0.0,
                        wastePct = 0.0,
                        confidence = 0.90,
                        source = LineSource.CALCULATOR
                    )
                }
            }
            if (descLower.contains("patch") || descLower.contains("repair") || descLower.contains("level") || descLower.contains("uneven")) {
                out += CalcLine(
                    phase = Phases.FLOORING,
                    trade = "carpenter",
                    description = "Feather-finish floor patch compound (25 lb bag)",
                    qty = 1.0,
                    unit = "bag",
                    materialUnitCost = 18.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.90,
                    source = LineSource.CALCULATOR
                )
            }

            // Subfloor 1/4" Underlayment Plywood Skin
            if (answerEffects.flags["subfloor_underlayment_skin"] == true || descLower.contains("underlayment skin") || descLower.contains("1/4 underlayment") || descLower.contains("1/4\" underlayment")) {
                val sheets = Math.max(1.0, Math.ceil(sqft / 32.0))
                out += CalcLine(
                    phase = Phases.FLOORING,
                    trade = "carpenter",
                    description = "1/4 in. x 4 ft. x 8 ft. Underlayment Plywood Sheets",
                    qty = sheets,
                    unit = "sheet",
                    materialUnitCost = 19.98,
                    laborUnitCost = 0.0,
                    wastePct = 0.05,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
                out += CalcLine(
                    phase = Phases.FLOORING,
                    trade = "carpenter",
                    description = "1-1/4 in. underlayment ring-shank flooring nails / staples (1 lb box)",
                    qty = Math.max(1.0, Math.ceil(sheets / 5.0)),
                    unit = "box",
                    materialUnitCost = 8.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }

            // Subfloor Self-Leveling Compound
            if (answerEffects.flags["subfloor_leveler"] == true || descLower.contains("self-level") || descLower.contains("leveling compound")) {
                val bags = Math.max(1.0, Math.ceil(sqft / 100.0))
                out += CalcLine(
                    phase = Phases.FLOORING,
                    trade = "carpenter",
                    description = "Self-Leveling Floor Underlayment Compound (50 lb bag)",
                    qty = bags,
                    unit = "bag",
                    materialUnitCost = 28.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
                out += CalcLine(
                    phase = Phases.FLOORING,
                    trade = "carpenter",
                    description = "Universal Floor Leveler Acrylic Primer (1 Qt)",
                    qty = 1.0,
                    unit = "ea",
                    materialUnitCost = 14.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }

            // Concrete Slab Moisture Barrier
            if (answerEffects.flags["concrete_moisture_barrier"] == true || descLower.contains("moisture barrier")) {
                out += CalcLine(
                    phase = Phases.FLOORING,
                    trade = "carpenter",
                    description = "6-Mil Concrete Vapor Barrier Film (500 sq ft roll)",
                    qty = Math.max(1.0, Math.ceil(sqft / 500.0)),
                    unit = "roll",
                    materialUnitCost = 39.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR
                )
            }
        }

        return out
    }
}
