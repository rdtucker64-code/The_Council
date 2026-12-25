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

/**
 * DETERMINISTIC EXISTING-DECK / REDECK HARDWARE & FRAMING TAKEOFF (Round Seven Fix 4)
 * Produces coherent, named material lines for stated deck work:
 *  - Joist hangers (both ends of each joist) + 10d hanger nails
 *  - Replacement posts (stock-cut 8-ft 4x4 ONLY when short post height/cutting is stated) + deck blocks
 *  - 5-inch structural lag screws for posts
 *  - Consolidated 2x8 front rim doubling / blocking lumber
 *  - Specialty stainless / coated / hidden deck fasteners scaled to area & railings
 *  - New stair materials (named stringers/treads when rise/width known, else flagged allowance)
 */
object DeckTakeoff {

    data class DeckTakeoffResult(
        val lines: List<CalcLine>,
        val warnings: List<String> = emptyList()
    )

    fun compute(
        brief: String,
        activePhases: List<WorkflowPhase>,
        answerEffects: AnswerEffects
    ): DeckTakeoffResult {
        val allTaskText = activePhases.flatMap { it.items.filter { i -> i.isIncluded } }.joinToString(" ") { it.description }
        val combined = "$brief $allTaskText ${answerEffects.notes.joinToString(" ")} ${answerEffects.raw.values.joinToString(" ")}".lowercase()
        val isDeckJob = combined.contains("deck") || combined.contains("redeck") || combined.contains("re-deck")
        if (!isDeckJob) return DeckTakeoffResult(emptyList())

        val lines = mutableListOf<CalcLine>()
        val warnings = mutableListOf<String>()
        val targetFramingPhase = activePhases.firstOrNull {
            val p = it.id.lowercase()
            p == Phases.FRAMING || p.contains("fram") || p.contains("reframe") || p.contains("deck") || p.contains("carpent")
        }?.id ?: activePhases.firstOrNull {
            val p = it.id.lowercase()
            !p.contains("demo") && !p.contains("site_prep") && !p.contains("clean")
        }?.id ?: Phases.FRAMING

        // Extract deck dimensions (e.g. "24x12")
        val dimMatch = Regex("""\b(\d+(?:\.\d+)?)\s*(?:ft|'|feet)?\s*[xX×]\s*(\d+(?:\.\d+)?)\s*(?:ft|'|feet)?\b""").find(combined)
        val dimA = dimMatch?.groupValues?.get(1)?.toDoubleOrNull()
        val dimB = dimMatch?.groupValues?.get(2)?.toDoubleOrNull()
        val deckLengthFt = if (dimA != null && dimB != null) maxOf(dimA, dimB) else null
        val deckSqft = answerEffects.takeoff[TakeoffKeys.DECK_SQFT]?.takeIf { it > 0.0 }
            ?: (if (dimA != null && dimB != null) dimA * dimB else 0.0)

        // 1. Joist hangers + hanger nails (when hangers are stated in brief, tasks, or answers)
        val hangersStated = combined.contains("joist hanger") || combined.contains("hangers to each end") ||
            combined.contains("hanger at each") || answerEffects.flags["deck_joist_hangers"] == true
        if (hangersStated) {
            val spacingIn = answerEffects.takeoff["deck.joist_spacing_in"]?.takeIf { it > 0.0 }
                ?: Regex("""\b(12|16|24)\s*(?:in\.?|\")?\s*(?:o\.?c\.?|on\s+center)\b""").find(combined)?.groupValues?.get(1)?.toDoubleOrNull()
                ?: 16.0
            val explicitJoistCount = (answerEffects.takeoff[TakeoffKeys.JOIST_COUNT]
                ?: answerEffects.takeoff["deck.joist_count"])?.takeIf { it > 0.0 }
            val explicitRimFt = answerEffects.takeoff["deck.rim_length_ft"]?.takeIf { it > 0.0 }
            val bothEnds = combined.contains("each end") || combined.contains("both end") ||
                answerEffects.flags["deck_hangers_both_ends"] != false

            val (joistCount, orientationConfirmed) = when {
                explicitJoistCount != null -> explicitJoistCount to true
                explicitRimFt != null -> (Math.floor(explicitRimFt * 12.0 / spacingIn) + 1.0) to true
                deckLengthFt != null -> (Math.floor(deckLengthFt * 12.0 / spacingIn) + 1.0) to false
                else -> 0.0 to false
            }

            if (joistCount > 0.0) {
                val hangerCount = if (bothEnds) joistCount * 2.0 else joistCount
                if (!orientationConfirmed) {
                    warnings += "Joist hanger count (${hangerCount.toInt()} ea for ${joistCount.toInt()} joists at ${spacingIn.toInt()} in. OC) assumed along ${deckLengthFt?.toInt()} ft dimension — confirm joist orientation/count."
                }
                lines += CalcLine(
                    phase = targetFramingPhase,
                    trade = "carpenter",
                    description = "Simpson Strong-Tie joist hangers (2x8 / 2x10 galvanized)",
                    qty = hangerCount,
                    unit = "ea",
                    materialUnitCost = 2.45,
                    wastePct = 0.0,
                    confidence = if (orientationConfirmed) 0.95 else 0.70,
                    source = LineSource.CALCULATOR,
                    fromMeasuredScope = true,
                    packageKind = "hangers_ea"
                )
                val hangerNailLbs = Math.max(0.5, hangerCount * 0.15)
                lines += CalcLine(
                    phase = targetFramingPhase,
                    trade = "carpenter",
                    description = "10d 1-1/2 in. structural connector joist hanger nails",
                    qty = hangerNailLbs,
                    unit = "lbs",
                    materialUnitCost = 4.50,
                    wastePct = 0.05,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR,
                    fromMeasuredScope = true,
                    packageKind = "nails_lbs"
                )
            } else {
                warnings += "Joist hangers requested, but deck dimension/joist count is unknown — confirm joist count."
            }
        }

        // 2. Replacement 4x4 support posts, deck blocks, and 5-inch structural lags
        val postCount = answerEffects.takeoff[TakeoffKeys.POST_COUNT]?.takeIf { it > 0.0 }
            ?: Regex("""\b(\d+)\s*(?:replacement\s+)?(?:4x4\s+)?posts?\b""").find(combined)?.groupValues?.get(1)?.toDoubleOrNull()
        val postsInScope = (postCount != null && postCount > 0.0) ||
            answerEffects.flags["deck_replace_posts"] == true ||
            (combined.contains("new 4x4 post") || combined.contains("replacement post"))
        if (postsInScope && answerEffects.flags["reuse_existing_posts"] != true) {
            val effectivePostCount = postCount ?: 4.0
            val explicitPurchased8ft = answerEffects.takeoff["deck.purchased_4x4_8ft"]?.takeIf { it > 0.0 }
            val postHeightFt = answerEffects.takeoff["deck.post_height_ft"]?.takeIf { it > 0.0 }
            val shortPostStated = (postHeightFt != null && postHeightFt <= 3.5) ||
                combined.contains("under 3 ft") || combined.contains("short post") ||
                combined.contains("cut from 8-ft") || combined.contains("four 8-ft 4x4")

            // Condition #3: only convert to fewer purchased 8-ft sticks when short height or cutting is actually stated
            val purchasedPosts = when {
                explicitPurchased8ft != null -> explicitPurchased8ft
                shortPostStated -> Math.ceil(effectivePostCount / 2.0).coerceAtLeast(1.0)
                else -> effectivePostCount
            }
            lines += CalcLine(
                phase = targetFramingPhase,
                trade = "carpenter",
                description = "4 in. x 4 in. x 8 ft. Ground Contact Pressure-Treated Timber Post",
                qty = purchasedPosts,
                unit = "ea",
                materialUnitCost = 31.09,
                wastePct = 0.0,
                confidence = if (postCount != null) 0.95 else 0.65,
                source = LineSource.CALCULATOR,
                fromMeasuredScope = true
            )

            // Deck blocks (when deck blocks are selected or stated)
            val blockCount = answerEffects.takeoff["deck.blocks"]?.takeIf { it > 0.0 }
                ?: Regex("""\b(\d+)\s*(?:concrete\s+)?(?:deck|pier)\s*blocks?\b""").find(combined)?.groupValues?.get(1)?.toDoubleOrNull()
                ?: if (answerEffects.flags["deck_blocks"] == true || combined.contains("deck block")) effectivePostCount else null
            if (blockCount != null && blockCount > 0.0) {
                lines += CalcLine(
                    phase = targetFramingPhase,
                    trade = "carpenter",
                    description = "Concrete Deck Block 10 in. x 10 in. x 8 in.",
                    qty = blockCount,
                    unit = "ea",
                    materialUnitCost = 18.34,
                    wastePct = 0.0,
                    confidence = 0.95,
                    source = LineSource.CALCULATOR,
                    fromMeasuredScope = true
                )
            }

            // 5-inch structural lags/screws scaled to post count (4 lags per post, 40 per pack)
            val lagPacks = Math.ceil((effectivePostCount * 4.0) / 40.0).coerceAtLeast(1.0)
            lines += CalcLine(
                phase = targetFramingPhase,
                trade = "carpenter",
                description = "5/16 in. x 5 in. Exterior Structural Wood Screws",
                qty = lagPacks,
                unit = "pack",
                materialUnitCost = 46.02,
                wastePct = 0.0,
                confidence = 0.90,
                source = LineSource.CALCULATOR,
                fromMeasuredScope = true
            )
        }

        // 3. Consolidated 2x8 front rim doubling / blocking lumber (when partial reframe / rim doubling / blocking stated)
        val needsRimOrBlocking = combined.contains("double the front rim") || combined.contains("front rim") ||
            combined.contains("rim doubling") || combined.contains("blocking") ||
            answerEffects.flags["deck_partial_reframe"] == true
        if (needsRimOrBlocking) {
            val rimBoards = if (deckLengthFt != null) Math.ceil(deckLengthFt / 12.0).coerceAtLeast(2.0) else 2.0
            val blockingBoards = if (combined.contains("blocking")) 2.0 else 0.0
            lines += CalcLine(
                phase = targetFramingPhase,
                trade = "carpenter",
                description = "2x8x12 Pressure-Treated Framing / Rim Lumber",
                qty = rimBoards + blockingBoards,
                unit = "ea",
                materialUnitCost = 22.50,
                wastePct = 0.0,
                confidence = 0.80,
                source = LineSource.CALCULATOR,
                fromMeasuredScope = true
            )
        }

        // 4. Decking / railing fasteners (stainless, hidden, or coated — scaled to deck area + railings)
        val hasDeckingOrRailings = combined.contains("decking") || combined.contains("redeck") ||
            combined.contains("re-deck") || combined.contains("railing")
        if (hasDeckingOrRailings && deckSqft > 0.0) {
            val railingBonusScrews = if (combined.contains("railing")) 42.0 else 0.0
            when {
                answerEffects.flags["fastener_stainless"] == true || combined.contains("stainless") -> {
                    val boxes = Math.ceil((deckSqft * 3.5 + railingBonusScrews) / 350.0).coerceAtLeast(1.0)
                    lines += CalcLine(
                        phase = targetFramingPhase,
                        trade = "carpenter",
                        description = "316 Stainless Steel Deck Screws (350-ct box)",
                        qty = boxes,
                        unit = "box",
                        materialUnitCost = 115.00,
                        wastePct = 0.0,
                        confidence = 0.75,
                        source = LineSource.CALCULATOR,
                        fromMeasuredScope = true
                    )
                }
                answerEffects.flags["fastener_hidden"] == true || combined.contains("hidden fastener") -> {
                    val boxes = Math.ceil(deckSqft / 50.0).coerceAtLeast(1.0)
                    lines += CalcLine(
                        phase = targetFramingPhase,
                        trade = "carpenter",
                        description = "Hidden Deck Fastener Clips & Screws (90-ct box)",
                        qty = boxes,
                        unit = "box",
                        materialUnitCost = 49.00,
                        wastePct = 0.0,
                        confidence = 0.75,
                        source = LineSource.CALCULATOR,
                        fromMeasuredScope = true
                    )
                }
                answerEffects.flags["fastener_coated"] == true -> {
                    val boxes = Math.ceil(deckSqft / 175.0).coerceAtLeast(1.0)
                    lines += CalcLine(
                        phase = targetFramingPhase,
                        trade = "carpenter",
                        description = "Exterior Coated Deck Screws (5 lb box)",
                        qty = boxes,
                        unit = "box",
                        materialUnitCost = 34.00,
                        wastePct = 0.0,
                        confidence = 0.75,
                        source = LineSource.CALCULATOR,
                        fromMeasuredScope = true
                    )
                }
            }
        }

        // 5. New stairs materials (when in scope and contractor supplies stairs)
        val stairsInScope = answerEffects.flags["deck_stairs_new"] == true ||
            Regex("""\b(?:new|build)\s+(?:set\s+of\s+)?stairs?\b""").containsMatchIn(combined)
        if (stairsInScope && answerEffects.flags["client_supplies_stairs"] != true) {
            val stairSteps = answerEffects.takeoff["deck.stair_steps"]?.takeIf { it > 0.0 }
            if (stairSteps != null) {
                lines += CalcLine(
                    phase = targetFramingPhase,
                    trade = "carpenter",
                    description = "2x12x12 Pressure-Treated Stair Stringer Lumber",
                    qty = 3.0,
                    unit = "ea",
                    materialUnitCost = 34.00,
                    wastePct = 0.0,
                    confidence = 0.75,
                    source = LineSource.CALCULATOR,
                    fromMeasuredScope = true
                )
                lines += CalcLine(
                    phase = targetFramingPhase,
                    trade = "carpenter",
                    description = "Pressure-Treated Stair Treads, Risers & Fasteners",
                    qty = stairSteps,
                    unit = "ea",
                    materialUnitCost = 18.00,
                    wastePct = 0.0,
                    confidence = 0.70,
                    source = LineSource.CALCULATOR,
                    fromMeasuredScope = true
                )
            } else {
                lines += CalcLine(
                    phase = targetFramingPhase,
                    trade = "carpenter",
                    description = "New deck stair materials allowance (stringers, treads, risers & fasteners — confirm rise & width)",
                    qty = 1.0,
                    unit = "lot",
                    materialUnitCost = 225.00,
                    wastePct = 0.0,
                    confidence = 0.45,
                    source = LineSource.CALCULATOR,
                    fromMeasuredScope = true
                )
                warnings += "New stairs in scope with unknown rise/width — confirm stair dimensions to replace allowance."
            }
        }

        return DeckTakeoffResult(lines, warnings)
    }
}
