package com.dmgallery.campfire.estimator

import java.util.UUID

/**
 * SCOPE-DRIVEN COST CALCULATOR
 * ─────────────────────────────────────────────────────────────────────────────
 * Calculates project costs strictly from approved Scope of Work items.
 *
 * For each approved task in each approved phase:
 *  1. Resolves required labor (hours & trade rate).
 *  2. Resolves required materials (quantity, unit, and unit cost from CostBook / receipts).
 *  3. Computes material waste and project fees.
 *
 * Prevents guessing or hallucinating arbitrary estimate lines: every cost line
 * traces directly to an approved scope task.
 */
object ScopeCostCalculator {

    data class CostCalculationResult(
        val projectId: String,
        val estimateId: String,
        val lines: List<EstimateLineEntity>,
        val fees: List<EstimateFeeEntity>
    )

    suspend fun calculate(
        projectId: String,
        estimateId: String,
        scope: ScopeWorkflow,
        costBookDao: CostBookDao,
        answerEffects: AnswerEffects = AnswerEffects()
    ): CostCalculationResult {
        val durationDays = answerEffects.takeoff[TakeoffKeys.DURATION_DAYS]
            ?: answerEffects.raw["q_duration"]?.let { Regex("""\d+(?:\.\d+)?""").find(it)?.value?.toDoubleOrNull() }
            ?: answerEffects.raw["duration"]?.let { Regex("""\d+(?:\.\d+)?""").find(it)?.value?.toDoubleOrNull() }
            ?: ScopeGenerator.findExplicitDuration(scope.brief)

        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = projectId,
            estimateId = estimateId,
            scope = scope,
            costBookDao = costBookDao,
            answerEffects = answerEffects,
            durationDays = durationDays
        )

        return CostCalculationResult(
            projectId = projectId,
            estimateId = estimateId,
            lines = result.lines,
            fees = result.fees
        )
    }

    fun estimateLaborHours(item: ScopeTaskItem, phaseId: String): Double {
        val desc = item.description.lowercase()

        // Check if explicit duration is mentioned (e.g. "2 days", "4 hours")
        val daysMatch = Regex("""(\d+(?:\.\d+)?)\s*days?""").find(desc)
        if (daysMatch != null) {
            val days = daysMatch.groupValues[1].toDoubleOrNull() ?: 1.0
            return days * 8.0
        }
        val hrsMatch = Regex("""(\d+(?:\.\d+)?)\s*(?:hrs?|hours?)""").find(desc)
        if (hrsMatch != null) {
            return hrsMatch.groupValues[1].toDoubleOrNull() ?: 4.0
        }
        if (item.unit.equals("hrs", ignoreCase = true) || item.unit.equals("hours", ignoreCase = true)) {
            return item.qty.coerceAtLeast(1.0)
        }

        val phase = phaseId.lowercase()
        val trade = item.trade.lowercase()

        // Domain & trade specific labor estimations
        return when {
            // Flooring
            phase.contains("floor") || desc.contains("floor") || desc.contains("lvp") || desc.contains("plank") -> {
                when {
                    desc.contains("underlayment") || desc.contains("subfloor") || desc.contains("prep") || desc.contains("patch") -> {
                        (item.qty * 0.015).coerceAtLeast(2.0)
                    }
                    desc.contains("tile") -> (item.qty * 0.08).coerceAtLeast(4.0)
                    else -> (item.qty * 0.045).coerceAtLeast(3.0)
                }
            }

            // Fine Woodworking / Furniture / Chessboards
            phase.contains("milling") || desc.contains("milling") || desc.contains("joint and plane") -> 4.0
            phase.contains("joinery") || desc.contains("joinery") || desc.contains("glue-up") || desc.contains("crosscut") -> 6.0
            phase.contains("finishing") || desc.contains("hand-rubbed") || desc.contains("oil-wax") -> 4.0
            desc.contains("buff") || desc.contains("felt") || desc.contains("corner feet") -> 1.5

            // Log Cabin Repair
            phase.contains("log") || desc.contains("log") || desc.contains("chink") -> {
                when {
                    desc.contains("dutchman") || desc.contains("timber restoration") || desc.contains("timber repair") -> 6.0
                    desc.contains("chink") || desc.contains("backer rod") -> 4.5
                    desc.contains("stain") || desc.contains("preservative") -> 3.5
                    else -> 4.0
                }
            }

            // Automotive
            trade.contains("mechanic") || phase.contains("diagnostics") || phase.contains("mechanical") || phase.contains("component_installation") -> {
                when {
                    desc.contains("diagnostic") || desc.contains("rack") || desc.contains("inspection") -> 1.5
                    desc.contains("disassembl") || desc.contains("drain") -> 2.5
                    desc.contains("install") || desc.contains("replacement") || desc.contains("torque") -> 3.5
                    desc.contains("fluid") || desc.contains("bleed") || desc.contains("road test") -> 1.5
                    else -> 3.0
                }
            }

            // Hauling / Dump Runs
            trade.contains("labor") || phase.contains("staging_loading") || phase.contains("transport_disposal") || desc.contains("dump") || desc.contains("haul") -> {
                when {
                    desc.contains("load") || desc.contains("stage") || desc.contains("sort") -> 3.0
                    desc.contains("transport") || desc.contains("disposal") || desc.contains("offload") -> 2.5
                    desc.contains("sweep") || desc.contains("rake") -> 1.0
                    else -> 3.0
                }
            }

            // Finish Carpentry & Trim
            phase == Phases.FINISH_CARPENTRY || desc.contains("baseboard") || desc.contains("trim") || desc.contains("molding") -> {
                if (item.unit == "lf") (item.qty * 0.06).coerceAtLeast(2.0) else 3.5
            }

            // Framing / Structural
            phase == Phases.FRAMING || phase.contains("framing") || phase.contains("structural") || desc.contains("rafter") || desc.contains("sheathing") || desc.contains("ledger") || desc.contains("beam") -> {
                when {
                    desc.contains("rafter") -> (item.qty * 0.75).coerceAtLeast(4.0)
                    desc.contains("sheathing") -> (item.qty * 0.03).coerceAtLeast(3.0)
                    desc.contains("ledger") || desc.contains("beam") -> 4.0
                    desc.contains("backing") || desc.contains("niche") -> 2.5
                    else -> 4.0
                }
            }

            // Drywall
            phase == Phases.DRYWALL || phase.contains("drywall") || desc.contains("drywall") || desc.contains("sheetrock") -> {
                (item.qty * 0.05).coerceAtLeast(3.0)
            }

            // Paint
            phase == Phases.PAINT || phase.contains("paint") || desc.contains("paint") || desc.contains("primer") -> {
                (item.qty * 0.03).coerceAtLeast(3.0)
            }

            // Roofing
            phase == Phases.ROOFING || phase.contains("roof") || desc.contains("roof") || desc.contains("shingle") -> {
                (item.qty * 0.04).coerceAtLeast(4.0)
            }

            // Plumbing
            phase == Phases.PLUMBING || phase.contains("plumb") || desc.contains("plumb") || desc.contains("drain") || desc.contains("valve") -> {
                when {
                    desc.contains("relocate") && desc.contains("drain") -> 5.0
                    desc.contains("valve") -> 3.5
                    desc.contains("pressure test") -> 1.0
                    desc.contains("trim kit") || desc.contains("head") -> 1.5
                    else -> 3.0
                }
            }

            // Electrical
            phase == Phases.ELECTRICAL || phase.contains("elect") || desc.contains("elect") || desc.contains("wire") -> {
                if (desc.contains("panel")) 6.0 else 3.0
            }

            // Site Prep / Demo / Cleanup / Fixtures
            phase == Phases.SITEPREP || phase.contains("site_prep") || desc.contains("site prep") || desc.contains("mobilize") -> 2.0
            phase == Phases.DEMO || phase.contains("demo") || desc.contains("demo") || desc.contains("tear out") -> if (desc.contains("tub") || desc.contains("shower")) 5.0 else 3.5
            phase == Phases.FIXTURES || phase.contains("fixture") -> if (desc.contains("shower") || desc.contains("tub")) 7.0 else 3.5
            phase == Phases.CLEANUP || phase.contains("cleanup") || desc.contains("cleanup") || desc.contains("vacuum") || desc.contains("walkthrough") -> 2.0

            else -> 3.0
        }
    }

    fun isMaterialRequired(item: ScopeTaskItem, phaseId: String): Boolean {
        val desc = item.description.lowercase()
        if (desc.contains("walkthrough") || desc.contains("inspection") ||
            desc.contains("test") || desc.contains("clear site") ||
            desc.contains("sweep") || desc.contains("wipe down") ||
            desc.contains("remove floor protection") || desc.contains("remove dust")
        ) {
            return false
        }
        return true
    }

    data class MaterialSpec(val name: String, val unit: String, val qty: Double, val defaultPrice: Double)

    fun resolveMaterialRequirement(
        item: ScopeTaskItem,
        phaseId: String,
        contextBrief: String = "",
        isPhaseSalvaged: Boolean = false
    ): MaterialSpec {
        val desc = item.description.lowercase()
        val phase = phaseId.lowercase()
        val trade = item.trade.lowercase()
        val contextLower = contextBrief.lowercase()

        // 1. CLEANUP check
        if (phase == Phases.CLEANUP || phase.contains("cleanup") || desc.contains("cleanup") || desc.contains("sweep") || desc.contains("vacuum") || desc.contains("walkthrough")) {
            return MaterialSpec("Heavy-Duty 42-Gal. Contractor Trash Bags", "pack", 1.0, 33.17)
        }

        // 2. SITEPREP check
        if (phase == Phases.SITEPREP || phase.contains("site_prep") || phase.contains("prep") || phase.contains("staging")) {
            return if (desc.contains("runner") || desc.contains("protection")) {
                MaterialSpec("Floor protection runner / Ram Board (100 ft roll)", "roll", 1.0, 38.00)
            } else {
                MaterialSpec("Poly dust barrier plastic & zipper kit", "lot", 1.0, 28.50)
            }
        }

        // 3. DEMO check
        if (phase == Phases.DEMO || phase.contains("demo") || desc.contains("demolish") || desc.contains("tear out") || desc.contains("remove")) {
            return if (desc.contains("dumpster") || desc.contains("dump fee") || desc.contains("disposal")) {
                MaterialSpec("Debris disposal and dump fee", "lot", 1.0, 150.00)
            } else {
                MaterialSpec("Heavy-Duty 42-Gal. Contractor Trash Bags", "pack", 1.0, 33.17)
            }
        }

        // 4. SALVAGED / REUSED Check (task-level or phase-wide)
        val isTaskSalvaged = desc.contains("salvage") || desc.contains("reinstall") || desc.contains("reuse") || desc.contains("keep") || desc.contains("existing") || desc.contains("repurpose") || desc.contains("reinstalled")
        val isSalvagedOrReused = isTaskSalvaged || isPhaseSalvaged || contextLower.contains("reinstall baseboard") || contextLower.contains("salvage baseboard")

        if (isSalvagedOrReused && (phase.contains("floor") || desc.contains("floor") || phase == Phases.FINISH_CARPENTRY || desc.contains("baseboard") || desc.contains("trim"))) {
            if (desc.contains("paint") || desc.contains("enamel") || desc.contains("finish")) {
                return MaterialSpec("1 Qt. Semi-Gloss Enamel Trim Paint", "can", 1.0, 24.50)
            }
            return MaterialSpec("", "", 0.0, 0.0)
        }

        return when {
            // Flooring
            phase.contains("floor") || desc.contains("floor") || desc.contains("lvp") || desc.contains("plank") -> {
                when {
                    desc.contains("underlayment") || desc.contains("vapor barrier") -> {
                        MaterialSpec("Acoustic Vapor Barrier Underlayment", "sqft", item.qty.coerceAtLeast(1.0), 0.45)
                    }
                    desc.contains("subfloor") || desc.contains("patch") || desc.contains("level") || desc.contains("repair") || desc.contains("uneven") -> {
                        MaterialSpec("Feather-Finish Floor Patch Compound (25 lb bag)", "bag", 2.0, 18.50)
                    }
                    desc.contains("tile") -> {
                        MaterialSpec("Ceramic / Porcelain Floor Tile and Thinset", "sqft", item.qty.coerceAtLeast(1.0), 4.60)
                    }
                    else -> {
                        MaterialSpec("Luxury Vinyl Plank (LVP) Flooring Cartons", "sqft", item.qty.coerceAtLeast(1.0), 2.85)
                    }
                }
            }

            // Baseboards & Trim
            phase == Phases.FINISH_CARPENTRY || desc.contains("baseboard") || desc.contains("trim") || desc.contains("threshold") -> {
                when {
                    desc.contains("baseboard") -> {
                        val lf = if (item.unit == "lf") item.qty else 80.0
                        MaterialSpec("Primed MDF Baseboard Trim Molding", "lf", lf, 2.25)
                    }
                    desc.contains("threshold") || desc.contains("transition") -> {
                        MaterialSpec("Matching Doorway Transition T-Molding", "ea", 2.0, 19.95)
                    }
                    desc.contains("paint") -> {
                        MaterialSpec("1 Qt. Semi-Gloss Enamel Trim Paint", "can", 1.0, 24.50)
                    }
                    else -> {
                        MaterialSpec("1 in. x 2 in. x 8 ft. Primed Wood Board", "ea", 3.0, 7.81)
                    }
                }
            }

            // Fine Woodworking / Chessboards
            phase.contains("milling") || phase.contains("joinery") || desc.contains("hardwood") || desc.contains("walnut") || desc.contains("maple") || desc.contains("cherry") || desc.contains("chess") -> {
                when {
                    desc.contains("finish") || desc.contains("oil") || desc.contains("wax") -> {
                        MaterialSpec("Hand-Rubbed Tung Oil / Satin Hard-Wax Finish", "can", 1.0, 34.00)
                    }
                    desc.contains("sandpaper") || desc.contains("abrasive") || desc.contains("glue") -> {
                        MaterialSpec("Titebond III Waterproof Wood Glue & Multi-Grit Sandpaper Assortment", "lot", 1.0, 26.50)
                    }
                    desc.contains("buff") || desc.contains("felt") || desc.contains("feet") -> {
                        MaterialSpec("Non-Marring Recessed Felt Corner Pads", "pack", 1.0, 8.50)
                    }
                    else -> {
                        MaterialSpec("FAS Kiln-Dried Hardwood Lumber Stock (Walnut & Hard Maple)", "lot", 1.0, 115.00)
                    }
                }
            }

            // Log Cabin Repair
            phase.contains("log") || desc.contains("log") || desc.contains("chink") -> {
                when {
                    desc.contains("chink") -> {
                        MaterialSpec("Elastomeric Acrylic Log Chinking Sealant (5 Gal)", "pail", 1.0, 245.00)
                    }
                    desc.contains("backer rod") -> {
                        MaterialSpec("Closed-Cell Foam Backer Rod (100 ft roll)", "roll", 1.0, 32.00)
                    }
                    desc.contains("stain") || desc.contains("preservative") -> {
                        MaterialSpec("Penetrating Exterior Log Stain & UV Wood Preservative", "gal", 2.0, 75.00)
                    }
                    else -> {
                        MaterialSpec("Replacement Timber Stock / Dutchman Half-Logs & Structural Screws", "lot", 1.0, 160.00)
                    }
                }
            }

            // Automotive
            trade.contains("mechanic") || phase.contains("diagnostics") || phase.contains("mechanical") || phase.contains("component_installation") -> {
                when {
                    desc.contains("fluid") || desc.contains("lubricant") -> {
                        MaterialSpec("Manufacturer Specification Fluids & Lubricants", "lot", 1.0, 48.00)
                    }
                    desc.contains("clean") || desc.contains("disposal") -> {
                        MaterialSpec("Shop Supplies, Gaskets & Environmental Disposal Fee", "lot", 1.0, 25.00)
                    }
                    else -> {
                        MaterialSpec("Replacement Mechanical Components / Hardware", "lot", 1.0, 185.00)
                    }
                }
            }

            // Hauling / Dump Runs
            trade.contains("labor") || phase.contains("transport_disposal") || desc.contains("dump") || desc.contains("haul") -> {
                if (desc.contains("tarp") || desc.contains("strap")) {
                    MaterialSpec("Heavy-Duty Cargo Tarps & Ratchet Tie-Down Straps", "lot", 1.0, 32.00)
                } else {
                    MaterialSpec("Municipal Transfer Station Disposal & Dump Fee", "lot", 1.0, 125.00)
                }
            }



            // Framing / Structural Timber
            phase == Phases.FRAMING || phase.contains("framing") || phase.contains("structural") || phase.contains("timber") ||
                desc.contains("ledger") || desc.contains("beam") || desc.contains("rafter") || desc.contains("sheathing") || desc.contains("joist") || desc.contains("stud") -> {
                when {
                    desc.contains("sheathing") -> {
                        val sheets = Math.ceil(item.qty / 32.0).coerceAtLeast(2.0)
                        MaterialSpec("5/8 in. x 4 ft. x 8 ft. Rated OSB Roof Sheathing", "sheet", sheets, 30.51)
                    }
                    desc.contains("rafter") -> MaterialSpec("2 in. x 8 in. x 8 ft. Kiln-Dried Framing Lumber Rafters", "ea", item.qty.coerceAtLeast(1.0), 9.32)
                    desc.contains("beam") -> MaterialSpec("2 in. x 8 in. x 10 ft. Kiln-Dried Framing Lumber for Beam", "ea", item.qty.coerceAtLeast(1.0), 18.24)
                    desc.contains("ledger") -> MaterialSpec("2 in. x 8 in. x 10 ft. Kiln-Dried Framing Lumber Ledger", "ea", item.qty.coerceAtLeast(1.0), 26.27)
                    desc.contains("hanger") -> MaterialSpec("2x8 Face-Mount Galvanized Rafter Hangers", "ea", item.qty.coerceAtLeast(1.0), 5.25)
                    desc.contains("flashing") -> MaterialSpec("10 ft. Galvanized Metal Z-Flashing", "ea", 1.0, 32.02)
                    desc.contains("stud") || desc.contains("2x4") -> MaterialSpec("2 in. x 4 in. x 8 ft. Prime Wood Stud", "ea", item.qty.coerceAtLeast(1.0), 7.31)
                    desc.contains("niche") || desc.contains("backing") -> MaterialSpec("Framing lumber & backing materials (${item.description})", item.unit.ifBlank { "ea" }, item.qty.coerceAtLeast(1.0), 32.50)
                    else -> MaterialSpec("Framing materials & lumber (${item.description})", item.unit.ifBlank { "lot" }, item.qty.coerceAtLeast(1.0), 45.00)
                }
            }

            // Plumbing
            phase == Phases.PLUMBING || phase.contains("plumb") -> {
                when {
                    desc.contains("drain") -> MaterialSpec("2 in. PVC DWV Drain Pipe and Fittings Assortment", "lot", 1.0, 49.20)
                    desc.contains("valve") -> MaterialSpec("Pressure-balanced shower mixing valve rough body & PEX fittings", "ea", 1.0, 125.00)
                    desc.contains("trim kit") || desc.contains("head") -> MaterialSpec("Shower trim kit, faceplate, and shower head", "ea", 1.0, 85.00)
                    else -> MaterialSpec("Plumbing supplies, PEX tubing, and brass fittings", "lot", 1.0, 35.00)
                }
            }

            // Drywall
            phase == Phases.DRYWALL || phase.contains("drywall") || phase.contains("sheetrock") -> {
                when {
                    desc.contains("backer") || desc.contains("greenboard") || desc.contains("cement") || desc.contains("shower") || desc.contains("tub") -> {
                        val sheets = Math.ceil(item.qty / 32.0).coerceAtLeast(1.0)
                        MaterialSpec("1/2 in. cement backer board sheets (3x5 ft)", "sheet", sheets, 18.50)
                    }
                    desc.contains("waterproof") || desc.contains("redgard") -> MaterialSpec("Liquid waterproofing membrane (1 gal)", "gal", 1.0, 68.00)
                    desc.contains("tape") || desc.contains("mesh") -> MaterialSpec("Self-Adhesive Fiberglass Mesh Drywall Joint Tape", "roll", 1.0, 18.95)
                    desc.contains("compound") || desc.contains("mud") -> MaterialSpec("Ready-to-Use All-Purpose Joint Compound", "tub", 1.0, 25.18)
                    else -> {
                        val sheets = Math.ceil(item.qty / 32.0).coerceAtLeast(1.0)
                        MaterialSpec("1/2\" Drywall Panel", "sheet", sheets, 22.00)
                    }
                }
            }

            // Fixtures (ONLY when the phase is explicitly fixtures/bathroom units)
            phase == Phases.FIXTURES || phase.contains("fixture") -> {
                when {
                    desc.contains("shower") || Regex("""\b(shower\s*stall|shower\s*unit|shower\s*pan)\b""", RegexOption.IGNORE_CASE).containsMatchIn(desc) -> {
                        MaterialSpec("Walk-in shower stall enclosure unit & install hardware", "ea", 1.0, 450.00)
                    }
                    desc.contains("tub") || desc.contains("bathtub") -> {
                        MaterialSpec("Bathtub unit & drain assembly", "ea", 1.0, 380.00)
                    }
                    desc.contains("tile") -> {
                        MaterialSpec("Wall tile, polymer-modified thin-set mortar & grout", "lot", 1.0, 185.00)
                    }
                    desc.contains("vanity") || desc.contains("sink") -> {
                        MaterialSpec("Bathroom vanity cabinet and faucet assembly", "ea", 1.0, 320.00)
                    }
                    desc.contains("toilet") -> {
                        MaterialSpec("Two-piece high-efficiency toilet and wax ring kit", "ea", 1.0, 195.00)
                    }
                    else -> {
                        MaterialSpec("Fixture mounting hardware and silicone sealant", "lot", 1.0, 24.50)
                    }
                }
            }

            // Paint
            phase == Phases.PAINT || phase.contains("paint") -> {
                val gals = Math.ceil(item.qty / 350.0).coerceAtLeast(1.0)
                if (desc.contains("primer") || desc.contains("sealer")) {
                    MaterialSpec("1 Gal. Interior Water-Based Primer-Sealer", "gal", gals, 30.18)
                } else {
                    MaterialSpec("1 Gal. Interior Satin Acrylic Latex Paint", "gal", gals, 44.18)
                }
            }

            // Roofing
            phase == Phases.ROOFING || phase.contains("roof") || desc.contains("shingle") -> {
                if (desc.contains("shingle")) {
                    MaterialSpec("Architectural Shingles", "lot", 1.0, 249.00)
                } else if (desc.contains("underlayment")) {
                    MaterialSpec("Synthetic Roofing Underlayment", "roll", 1.0, 60.00)
                } else {
                    MaterialSpec("Roofing Flashing and Gasketed Fasteners", "lot", 1.0, 46.00)
                }
            }

            // Cleanup
            phase == Phases.CLEANUP || phase.contains("cleanup") -> {
                MaterialSpec("Heavy-Duty 42-Gal. Contractor Trash Bags", "pack", 1.0, 33.17)
            }

            // Universal graceful fallback based on unit (never default to screws!)
            else -> {
                when (item.unit.lowercase()) {
                    "sqft" -> MaterialSpec("Materials & supplies (${item.description})", "sqft", item.qty.coerceAtLeast(1.0), 3.50)
                    "lf" -> MaterialSpec("Materials & supplies (${item.description})", "lf", item.qty.coerceAtLeast(1.0), 3.00)
                    "ea" -> MaterialSpec("Hardware & components (${item.description})", "ea", item.qty.coerceAtLeast(1.0), 25.00)
                    else -> MaterialSpec("Project materials & supplies allowance (${item.description})", "lot", 1.0, 50.00)
                }
            }
        }
    }

    suspend fun lookupCostBookPrice(
        productName: String,
        unit: String,
        costBookDao: CostBookDao,
        materialUnitCost: Double = 1.0
    ): Double? {
        val d = productName.lowercase()
        if (materialUnitCost == 0.0 ||
            d.contains("client supplied") || d.contains("supplied by client") || d.contains("client-supplied") ||
            d.contains("salvage") || d.contains("reinstall") || d.contains("reuse") || d.contains("keep existing")
        ) {
            return null
        }

        val keywords = productName.lowercase()
            .split(Regex("""[^a-z0-9]+"""))
            .filter { it.length >= 4 }

        for (kw in keywords) {
            val hit = try { costBookDao.findByName(kw) } catch (_: Throwable) { null }
            if (hit != null && hit.lastUnitCost > 0.0 && hit.unit.equals(unit, ignoreCase = true)) {
                return hit.lastUnitCost
            }
        }
        return null
    }

    suspend fun isCostBookMatch(
        productName: String,
        unit: String,
        costBookDao: CostBookDao,
        materialUnitCost: Double = 1.0
    ): Boolean {
        val d = productName.lowercase()
        if (materialUnitCost == 0.0 ||
            d.contains("client supplied") || d.contains("supplied by client") || d.contains("client-supplied") ||
            d.contains("salvage") || d.contains("reinstall") || d.contains("reuse") || d.contains("keep existing")
        ) {
            return false
        }

        val keywords = productName.lowercase()
            .split(Regex("""[^a-z0-9]+"""))
            .filter { it.length >= 4 }

        for (kw in keywords) {
            val hit = try { costBookDao.findByName(kw) } catch (_: Throwable) { null }
            if (hit != null && hit.lastUnitCost > 0.0 && hit.unit.equals(unit, ignoreCase = true)) {
                return true
            }
        }
        return false
    }
}
