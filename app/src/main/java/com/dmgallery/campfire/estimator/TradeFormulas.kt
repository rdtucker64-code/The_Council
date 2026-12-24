package com.dmgallery.campfire.estimator

/**
 * DETERMINISTIC CONSTRUCTION FORMULAS
 * ─────────────────────────────────────────────────────────────────────────────
 * Precise arithmetic conversion from dimensions (sqft, lnft, counts) to exact
 * bills of materials (studs, sheets, gallons, fasteners, boxes).
 *
 * Used when the LLM identifies structured bulk work (e.g., "frame 100 lnft wall",
 * "install 400 sqft drywall", "paint 250 sqft walls").
 */
object TradeFormulas {

    /**
     * Wall Framing Takeoff:
     * - Studs: (linear_ft * 12 / spacing_in) + 15% corners, intersections, openings
     * - Bottom plate: 1x linear_ft
     * - Top plates: 2x linear_ft (double top plate)
     * - Sinker nails: 0.25 lbs per 10 linear ft
     * - Sill anchors: 1 per 4 linear ft
     */
    fun computeFramingWall(
        linearFt: Double,
        heightFt: Double = 8.0,
        spacingIn: Double = 16.0,
        isExterior: Boolean = false
    ): List<CalcLine> {
        val lf = Math.max(1.0, linearFt)
        val studSize = if (isExterior) "2x6" else "2x4"
        val studPrice = if (isExterior) EstimatorDefaults.FALLBACK_2X6 else EstimatorDefaults.FALLBACK_2X4
        val studLength = if (heightFt > 9.0) "10 ft" else "8 ft"

        val rawStuds = Math.ceil(lf * 12.0 / spacingIn)
        val totalStuds = Math.ceil(rawStuds * 1.15) // corners + T-intersections

        val bottomPlateLf = lf
        val topPlateLf = lf * 2.0 // double top plate

        val lines = mutableListOf<CalcLine>()

        // 1. Studs (totalStuds already includes 15% overage for corners/openings/waste -> wastePct = 0.0)
        lines += CalcLine(
            phase = Phases.FRAMING,
            trade = "carpenter",
            description = "$studSize x $studLength Spruce-Pine-Fir KD Stud",
            qty = totalStuds,
            unit = "ea",
            materialUnitCost = studPrice,
            laborUnitCost = 0.0,
            wastePct = 0.0,
            confidence = 0.95,
            source = LineSource.CALCULATOR
        )

        // 2. Plates
        lines += CalcLine(
            phase = Phases.FRAMING,
            trade = "carpenter",
            description = "$studSize KD framing lumber for plates (bottom sill & double top plate)",
            qty = bottomPlateLf + topPlateLf,
            unit = "lf",
            materialUnitCost = if (isExterior) 2.25 else 1.45,
            laborUnitCost = 0.0,
            wastePct = 0.10,
            confidence = 0.95,
            source = LineSource.CALCULATOR
        )

        // 3. Fasteners and anchors from TradeRelations
        lines += TradeRelations.findIncidentalItems("wall framing studs partition", Phases.FRAMING, lf, "lf")
        lines += TradeRelations.findIncidentalItems("bottom plate sill", Phases.FRAMING, lf, "lf")

        return lines.distinctBy { it.description }.map { it.copy(fromMeasuredScope = true) }
    }

    /**
     * Drywall Takeoff:
     * - Sheets (4x8 = 32 sqft): ceil(sqft / 32) * 1.10 (waste)
     * - Screws: 1 lb per 4 sheets
     * - Joint tape: 1 roll (250 ft) per 10 sheets
     * - Joint compound: 1 bucket (4.5 gal) per 12 sheets
     * - Sanding sponges: 2 ea per 200 sqft
     */
    fun computeDrywall(
        sqft: Double,
        thickness: String = "1/2 in.",
        isMoistureResistant: Boolean = false
    ): List<CalcLine> {
        val s = Math.max(10.0, sqft)
        val sheetCount = Math.max(1.0, Math.ceil(Money.round(s * 1.10) / 32.0))
        val panelType = if (isMoistureResistant) "Greenboard MR Water-Resistant Drywall / Cement Backer Board" else "Standard Drywall Panel"
        val panelCost = if (isMoistureResistant) 26.50 else EstimatorDefaults.FALLBACK_DRYWALL_SHEET

        val lines = mutableListOf<CalcLine>()

        // 1. Panels (sheetCount already includes 10% waste overage -> wastePct = 0.0)
        lines += CalcLine(
            phase = Phases.DRYWALL,
            trade = "drywall",
            description = "$thickness x 4 ft x 8 ft $panelType",
            qty = sheetCount,
            unit = "sheet",
            materialUnitCost = panelCost,
            laborUnitCost = 0.0,
            wastePct = 0.0,
            confidence = 0.95,
            source = LineSource.CALCULATOR
        )

        // 2. Screws, mud, tape, sanding from TradeRelations
        lines += TradeRelations.findIncidentalItems("drywall panels sheets", Phases.DRYWALL, sheetCount, "sheet")

        return lines.distinctBy { it.description }.map { it.copy(fromMeasuredScope = true) }
    }

    /**
     * Painting Takeoff:
     * - Primer: ceil(sqft / 350) gallons
     * - Paint: ceil(sqft * coats / 350) gallons
     * - Tape, rollers, brush, drop cloths
     */
    fun computePainting(
        sqft: Double,
        coats: Int = 2,
        includePrimer: Boolean = true,
        includePaint: Boolean = true,
        includeSundries: Boolean = true
    ): List<CalcLine> {
        val s = Math.max(10.0, sqft)
        val lines = mutableListOf<CalcLine>()

        if (includePrimer) {
            val primerGallons = Math.max(1.0, Math.ceil(s / 350.0))
            lines += CalcLine(
                phase = Phases.PAINT,
                trade = "painter",
                description = "Multi-purpose interior drywall & surface primer (1 gal can)",
                qty = primerGallons,
                unit = "gal",
                materialUnitCost = 28.00,
                laborUnitCost = 0.0,
                wastePct = 0.0, // whole gallons are billed as bought; no fractional waste on a package
                confidence = 0.95,
                source = LineSource.CALCULATOR
            )
        }

        if (includePaint) {
            val paintGallons = Math.max(1.0, Math.ceil(s * coats / 350.0))
            lines += CalcLine(
                phase = Phases.PAINT,
                trade = "painter",
                description = "Premium interior acrylic latex paint ($coats coats, 1 gal can)",
                qty = paintGallons,
                unit = "gal",
                materialUnitCost = 52.00,
                laborUnitCost = 0.0,
                wastePct = 0.0,
                confidence = 0.95,
                source = LineSource.CALCULATOR
            )
        }

        // Sundries (tape, roller covers, brushes)
        if (includeSundries) {
            lines += TradeRelations.findIncidentalItems("interior wall paint", Phases.PAINT, s, "sqft")
        }

        return lines.distinctBy { it.description }.map { it.copy(fromMeasuredScope = true) }
    }

    /**
     * Flooring Takeoff:
     * - LVP / Vinyl Plank cartons: sqft * 1.10 (waste) / 20 sqft per carton
     * - Underlayment rolls: sqft * 1.05 / 100 sqft per roll
     * - Transitions & Installation spacers
     */
    fun computeFlooring(
        sqft: Double,
        materialName: String = "Luxury Vinyl Plank (LVP)"
    ): List<CalcLine> {
        val s = Math.max(10.0, sqft)
        val lines = mutableListOf<CalcLine>()

        // Cartons already include 10% waste overage -> wastePct = 0.0
        val cartons = Math.max(1.0, Math.ceil(Money.round(s * 1.10) / 20.0))
        lines += CalcLine(
            phase = Phases.FLOORING,
            trade = "carpenter",
            description = "$materialName Flooring (approx 20 sq ft / carton)",
            qty = cartons,
            unit = "carton",
            materialUnitCost = 58.00,
            laborUnitCost = 0.0,
            wastePct = 0.0,
            confidence = 0.90,
            source = LineSource.CALCULATOR
        )

        lines += TradeRelations.findIncidentalItems("lvp flooring", Phases.FLOORING, s, "sqft")

        return lines.distinctBy { it.description }.map { it.copy(fromMeasuredScope = true) }
    }

    /**
     * Checks if a line description describes a bulk dimensional task that matches
     * a exact calculator.
     */
    fun matchAndCompute(
        description: String,
        phase: String,
        answerEffects: AnswerEffects = AnswerEffects(),
        itemQty: Double? = null,
        itemUnit: String? = null
    ): List<CalcLine>? {
        val d = description.lowercase()

        // 0. Demo / removal guard: never bill new bulk installation materials during demo/prep.
        //    Word-boundary match so "...where the shower stall was removed" (a patch task) is NOT a demo task.
        if (phase.equals(Phases.DEMO, ignoreCase = true) ||
            phase.equals(Phases.SITEPREP, ignoreCase = true) ||
            Regex("""\b(?:remove|removing|removal)\b""").containsMatchIn(d) ||
            d.contains("tear out") || d.contains("demo") ||
            d.contains("rip out") || d.contains("strip") || d.contains("scrape") || d.contains("vacuum")
        ) {
            return null
        }

        // 1. Framing match (only wall framing / partition walls, not beams or ledgers)
        val lnftMatch = Regex("""(\d+(?:\.\d+)?)\s*(?:linear\s*ft|lin\s*ft|lnft|lf)""").find(d)
        val isWallFraming = d.contains("wall fram") || d.contains("frame wall") || d.contains("framing wall") ||
            d.contains("partition") || (d.contains("wall") && d.contains("stud")) ||
            ((phase.equals(Phases.FRAMING, ignoreCase = true) || d.contains("fram")) &&
                !d.contains("beam") && !d.contains("ledger") && !d.contains("rafter") && !d.contains("joist"))

        val lf = (if (itemUnit?.equals("lf", ignoreCase = true) == true || itemUnit?.equals("lnft", ignoreCase = true) == true) itemQty else null)
            ?: lnftMatch?.groupValues?.get(1)?.toDoubleOrNull()
            ?: 0.0

        if (lf > 0.0 && isWallFraming) {
            return computeFramingWall(lf, isExterior = d.contains("exterior") || d.contains("2x6"))
        }

        // 2. Drywall match
        val sqftMatch = Regex("""(\d+(?:\.\d+)?)\s*(?:sq\s*ft|sqft|sf|square\s*feet)""").find(d)
        val sqft = (if (itemUnit?.equals("sqft", ignoreCase = true) == true || itemUnit?.equals("sf", ignoreCase = true) == true) itemQty else null)
            ?: sqftMatch?.groupValues?.get(1)?.toDoubleOrNull()
            ?: 0.0

        if (sqft > 0.0) {
            // Primer-only / finish-coat tasks are PAINTING work even when they sit in a Drywall phase:
            // they must never run the drywall-sheet formula (that billed 3 sheets for an 80 sq ft primer coat).
            val hasPrime = Regex("""\bprim(?:e|er|ing)\b""").containsMatchIn(d)
            val hasPaintWord = Regex("""\b(?:paint|painting|finish\s+coat)\b""").containsMatchIn(d)
            val isHangDrywall = (d.contains("drywall") || d.contains("sheetrock")) &&
                Regex("""\b(?:hang|install|patch|replace|repair|frame)\b""").containsMatchIn(d) && !hasPrime && !hasPaintWord
            if ((hasPrime || hasPaintWord) && !isHangDrywall) {
                val coats = if (d.contains("1 coat") || d.contains("one coat")) 1 else 2
                return when {
                    hasPrime && !hasPaintWord -> computePainting(sqft, coats, includePrimer = true, includePaint = false, includeSundries = false)
                    d.contains("finish coat") && !hasPrime -> computePainting(sqft, coats, includePrimer = false)
                    else -> computePainting(sqft, coats)
                }
            }
            if (phase.equals(Phases.DRYWALL, ignoreCase = true) || d.contains("drywall") || d.contains("sheetrock")) {
                return computeDrywall(sqft, isMoistureResistant = d.contains("greenboard") || d.contains("bathroom") || d.contains("shower") || d.contains("backer"))
            }
            if (phase.equals(Phases.PAINT, ignoreCase = true) || d.contains("paint")) {
                return computePainting(sqft, coats = if (d.contains("1 coat") || d.contains("one coat")) 1 else 2)
            }
            if (sqftMatch != null && Phases.isFinishFlooring(phase, description)) {
                return computeFlooring(sqft)
            }
        }

        return null
    }
}
