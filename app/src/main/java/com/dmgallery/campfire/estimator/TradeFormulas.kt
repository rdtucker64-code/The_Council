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
            val postHeightFt = (answerEffects.takeoff["deck.post_height_ft"]
                ?: answerEffects.takeoff["deck.height_ft"])?.takeIf { it > 0.0 }
            val shortPostStated = answerEffects.flags["deck_short_posts"] == true ||
                (postHeightFt != null && postHeightFt <= 3.5) ||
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

        // 3. Consolidated 2x8 front rim doubling / replacement / blocking lumber (even if LLM scope text omitted repeating it)
        val rawAnswersText = answerEffects.raw.values.joinToString(" ").lowercase()
        val needsRimOrBlocking = combined.contains("double the front rim") || combined.contains("double front rim") ||
            combined.contains("front rim") || combined.contains("rim doubling") || combined.contains("blocking") ||
            combined.contains("replace rim") || rawAnswersText.contains("rim") || rawAnswersText.contains("blocking") ||
            answerEffects.flags["deck_partial_reframe"] == true ||
            answerEffects.flags["deck_rim_double"] == true ||
            answerEffects.flags["deck_rim_replace"] == true ||
            answerEffects.flags["deck_blocking"] == true
        if (needsRimOrBlocking) {
            val rimBoards = if (deckLengthFt != null) Math.ceil(deckLengthFt / 12.0).coerceAtLeast(2.0) else 2.0
            val blockingBoards = if (combined.contains("blocking") || rawAnswersText.contains("blocking") || answerEffects.flags["deck_blocking"] == true) 2.0 else 0.0
            lines += CalcLine(
                phase = targetFramingPhase,
                trade = "carpenter",
                description = "2x8x12 Pressure-Treated Framing / Rim Lumber",
                qty = rimBoards + blockingBoards,
                unit = "ea",
                materialUnitCost = 22.50,
                wastePct = 0.0,
                confidence = 0.85,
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

        // 5. New stairs materials — named lumber when height/rise or steps are known; flagged allowance only when unknown (Round Eight Fix 2)
        val stairsInScope = answerEffects.flags["deck_stairs_new"] == true ||
            Regex("""\b(?:new|build)\s+(?:set\s+of\s+)?stairs?\b""").containsMatchIn(combined)
        if (stairsInScope && answerEffects.flags["client_supplies_stairs"] != true) {
            val explicitSteps = answerEffects.takeoff["deck.stair_steps"]?.takeIf { it > 0.0 }
            val knownDeckHeightFt = answerEffects.takeoff["deck.height_ft"]?.takeIf { it > 0.0 }
            val derivedSteps = explicitSteps ?: knownDeckHeightFt?.let { hFt ->
                Math.round(hFt * 12.0 / 7.5).toDouble().coerceAtLeast(2.0)
            }
            if (derivedSteps != null) {
                val stairWidthFt = answerEffects.takeoff["deck.stair_width_ft"]?.takeIf { it > 0.0 } ?: 4.0
                val stringerCount = if (stairWidthFt <= 4.0) 3.0 else (Math.ceil(stairWidthFt * 12.0 / 16.0) + 1.0)
                val (stringerDesc, stringerCost) = when {
                    derivedSteps <= 5.0 -> "2x12x8 Pressure-Treated Stair Stringer Lumber" to 24.50
                    derivedSteps <= 8.0 -> "2x12x12 Pressure-Treated Stair Stringer Lumber" to 34.00
                    else -> "2x12x16 Pressure-Treated Stair Stringer Lumber" to 46.00
                }
                lines += CalcLine(
                    phase = targetFramingPhase,
                    trade = "carpenter",
                    description = stringerDesc,
                    qty = stringerCount,
                    unit = "ea",
                    materialUnitCost = stringerCost,
                    wastePct = 0.0,
                    confidence = 0.80,
                    source = LineSource.CALCULATOR,
                    fromMeasuredScope = true
                )
                val treadBoards = Math.ceil((derivedSteps * 2.0 * stairWidthFt) / 8.0).coerceAtLeast(2.0)
                lines += CalcLine(
                    phase = targetFramingPhase,
                    trade = "carpenter",
                    description = "5/4x6x8 Pressure-Treated Stair Tread Boards",
                    qty = treadBoards,
                    unit = "ea",
                    materialUnitCost = 14.50,
                    wastePct = 0.0,
                    confidence = 0.75,
                    source = LineSource.CALCULATOR,
                    fromMeasuredScope = true
                )
            } else {
                lines += CalcLine(
                    phase = targetFramingPhase,
                    trade = "carpenter",
                    description = "New deck stair materials allowance (stringers, treads, risers & fasteners — confirm deck height/rise & stair width)",
                    qty = 1.0,
                    unit = "lot",
                    materialUnitCost = 225.00,
                    wastePct = 0.0,
                    confidence = 0.45,
                    source = LineSource.CALCULATOR,
                    fromMeasuredScope = true
                )
                warnings += "New stairs in scope with unknown deck height/rise & width — confirm stair dimensions to replace allowance."
            }
        }

        return DeckTakeoffResult(lines, warnings)
    }
}

/**
 * DETERMINISTIC EXTERIOR WALL FRAMING TAKEOFF (Round Eight Fix 6)
 * ─────────────────────────────────────────────────────────────────────────────
 * Computes perimeter-scale studs, named bottom & double top plate lumber, wall sheathing sheets,
 * and scaled 16d framing + 8d sheathing nails from footprint/perimeter, wall height, and stud spacing.
 * Respects KD bottom plate / no PT sill, header exclusions, and exterior-only constraints.
 */
object ExteriorWallTakeoff {

    data class WallTakeoffResult(
        val lines: List<CalcLine>,
        val warnings: List<String> = emptyList(),
        val noPtSill: Boolean = false,
        val excludeHeaders: Boolean = false,
        val exteriorOnly: Boolean = false
    )

    fun isExteriorWallFramingJob(brief: String, activePhases: List<WorkflowPhase> = emptyList()): Boolean {
        if (ScopeGenerator.isExistingDeckOrRedeck(brief)) return false
        val combined = (brief + " " + activePhases.flatMap { it.items }.joinToString(" ") { it.description }).lowercase()
        val hasWallContext = combined.contains("exterior wall") || combined.contains("frame wall") ||
            combined.contains("wall framing") ||
            (combined.contains("wall") && (combined.contains("2x6") || combined.contains("2x4") || combined.contains("stud") || combined.contains("sheath") || combined.contains("top plate") || combined.contains("bottom plate")))
        if (!hasWallContext) return false
        val hasFootprintOrPerimeter = Regex("""\b\d+(?:\.\d+)?\s*(?:ft|'|feet)?\s*[xX×]\s*\d+(?:\.\d+)?\b""").containsMatchIn(combined) ||
            Regex("""\b\d+(?:\.\d+)?\s*(?:lf|lnft|linear\s*(?:ft|feet))\b""").containsMatchIn(combined)
        return hasFootprintOrPerimeter
    }

    fun compute(
        brief: String,
        activePhases: List<WorkflowPhase>,
        answerEffects: AnswerEffects = AnswerEffects()
    ): WallTakeoffResult {
        if (!isExteriorWallFramingJob(brief, activePhases)) return WallTakeoffResult(emptyList())

        val combined = buildString {
            append(brief).append(' ')
            append(answerEffects.notes.joinToString(" ")).append(' ')
            append(answerEffects.raw.values.joinToString(" ")).append(' ')
            for (p in activePhases) {
                append(p.name).append(' ')
                for (it in p.items.filter { it.isIncluded }) append(it.description).append(' ')
            }
        }.lowercase()

        // 1. Perimeter linear feet: explicit WALL_LINEAR_FT or 2*(L+W) from footprint (e.g. 28x32 -> 120 lf)
        val explicitLf = answerEffects.takeoff[TakeoffKeys.WALL_LINEAR_FT]?.takeIf { it > 0.0 }
            ?: Regex("""\b(\d+(?:\.\d+)?)\s*(?:lf|lnft|linear\s*(?:ft|feet))\b""").find(combined)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it > 0.0 }
        val footprintMatch = Regex("""\b(\d+(?:\.\d+)?)\s*(?:ft|'|feet)?\s*[xX×]\s*(\d+(?:\.\d+)?)\s*(?:ft|'|feet)?\b""").find(combined)
        val footprintPerimeter = if (footprintMatch != null) {
            val l = footprintMatch.groupValues[1].toDoubleOrNull()
            val w = footprintMatch.groupValues[2].toDoubleOrNull()
            // Ignore lumber dimensions like 2x6 or 4x8
            if (l != null && w != null && l >= 8.0 && w >= 8.0) 2.0 * (l + w) else null
        } else null
        val perimeterLf = explicitLf ?: footprintPerimeter ?: return WallTakeoffResult(emptyList())

        val targetPhase = activePhases.firstOrNull {
            it.id == Phases.FRAMING || it.id.contains("fram", ignoreCase = true) || it.id.contains("struct", ignoreCase = true) || it.id.contains("wall", ignoreCase = true)
        }?.id ?: Phases.FRAMING

        val lines = mutableListOf<CalcLine>()
        val warnings = mutableListOf<String>()

        // 2. Wall height (explicit takeoff, brief regex like "9 ft", or default 8 ft with warning)
        val heightMatch = Regex("""\b(8|9|10|12)\s*(?:ft|'|feet|-ft|-foot)\s*(?:tall\s+|high\s+)?(?:2x[46]\s+)?(?:exterior\s+)?walls?\b|\bwalls?\s+(?:are\s+)?(8|9|10|12)\s*(?:ft|'|feet)\b|\b(8|9|10|12)\s*(?:ft|'|feet)\s+(?:high|tall|wall\s+height)\b""").find(combined)
        val parsedHeight = heightMatch?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.toDoubleOrNull()
        val heightFromTakeoff = (answerEffects.takeoff["wall.height_ft"]
            ?: answerEffects.takeoff["walls.height_ft"]
            ?: answerEffects.takeoff["ceiling.height_ft"])?.takeIf { it > 0.0 }
        val wallHeightFt = heightFromTakeoff ?: parsedHeight ?: 8.0
        if (heightFromTakeoff == null && parsedHeight == null) {
            warnings += "Wall height not stated — assumed 8 ft wall height for stud length and sheathing area."
        }

        // 3. Stud spacing (ask/warn if unknown; never silently assume without warning)
        val spacingFromTakeoff = answerEffects.takeoff["wall.stud_spacing_in"]?.takeIf { it > 0.0 }
        val spacingFromText = Regex("""\b(12|16|24)\s*(?:in\.?|\")?\s*(?:o\.?c\.?|on\s+center)\b""").find(combined)?.groupValues?.get(1)?.toDoubleOrNull()
        val spacingConfirmed = spacingFromTakeoff != null || spacingFromText != null
        val spacingIn = spacingFromTakeoff ?: spacingFromText ?: 16.0
        if (!spacingConfirmed) {
            warnings += "Wall stud spacing not confirmed — provisionally calculated at 16 in. OC (confirm 16 in. vs 24 in. OC)."
        }

        // 4. Stud size, exclusions, plate type, sheathing type
        val is2x4 = combined.contains("2x4") && !combined.contains("2x6")
        val studNominal = if (is2x4) "2x4" else "2x6"
        val kdBottomPlate = Regex("""\bkd\s+bottom\s+plate\b|\bkd\s+sill\b|\bno\s+pt\s+sill\b|\bno\s+pressure[\s-]?treated\b""").containsMatchIn(combined)
        val ptSillRequested = !kdBottomPlate && Regex("""\bpt\s+sill\b|\bpressure[\s-]?treated\s+(?:sill|bottom)\s+plate\b|\bconcrete\s+slab\b""").containsMatchIn(combined)
        val noPtSill = kdBottomPlate || !ptSillRequested
        val excludeHeaders = Regex("""\bheader(?:s|\s+material)?\s+(?:excluded|omitted|not\s+included|by\s+others)\b|\bno\s+header(?:s|\s+material)?\b|\bexclude\s+header""").containsMatchIn(combined)
        val exteriorOnly = Regex("""\bexterior\s+walls?\s+only\b|\bexterior\s+only\b|\bno\s+interior\s+walls?\b""").containsMatchIn(combined)
        val doubleTopPlate = !Regex("""\bsingle\s+top\s+plate\b""").containsMatchIn(combined)

        // 5. Studs: perimeter / spacing + 1 + 15% corners/ends/intersections
        val rawStuds = Math.ceil(perimeterLf * 12.0 / spacingIn) + 1.0
        val totalStuds = Math.ceil(rawStuds * 1.15)
        val (studDesc, studPrice) = when {
            is2x4 && wallHeightFt <= 8.5 -> "2 in. x 4 in. x 8 ft. Prime Wood Stud" to 7.31
            is2x4 -> "2x4 x 104-5/8 in. (9 ft) KD Framing Stud" to 8.25
            wallHeightFt <= 8.5 -> "2x6 x 92-5/8 in. (8 ft) KD Framing Stud" to 8.25
            wallHeightFt <= 9.5 -> "2x6 x 104-5/8 in. (9 ft) KD Framing Stud" to 9.50
            else -> "2x6x10 Framing Lumber" to 18.00
        }
        lines += CalcLine(
            phase = targetPhase,
            trade = "carpenter",
            description = studDesc,
            qty = totalStuds,
            unit = "ea",
            materialUnitCost = studPrice,
            wastePct = 0.0,
            confidence = if (spacingConfirmed) 0.90 else 0.70,
            source = LineSource.CALCULATOR,
            fromMeasuredScope = true
        )

        // 6. Named Bottom Plate & Top Plate Lumber (12-ft boards, 8% cut waste)
        val bottomPlateBoards = Math.ceil((perimeterLf * 1.08) / 12.0).coerceAtLeast(1.0)
        val topPlateMultiplier = if (doubleTopPlate) 2.0 else 1.0
        val topPlateBoards = Math.ceil((perimeterLf * topPlateMultiplier * 1.08) / 12.0).coerceAtLeast(1.0)
        val platePrice = if (is2x4) 7.50 else 12.50

        if (ptSillRequested) {
            lines += CalcLine(
                phase = targetPhase,
                trade = "carpenter",
                description = "${studNominal}x12 Pressure-Treated Sill Plate Lumber",
                qty = bottomPlateBoards,
                unit = "ea",
                materialUnitCost = if (is2x4) 9.50 else 15.50,
                wastePct = 0.0,
                confidence = 0.85,
                source = LineSource.CALCULATOR,
                fromMeasuredScope = true
            )
            lines += CalcLine(
                phase = targetPhase,
                trade = "carpenter",
                description = "1/2 in. x 7 in. wedge anchor bolts / Tapcon concrete screws",
                qty = Math.ceil(perimeterLf / 4.0).coerceAtLeast(4.0),
                unit = "ea",
                materialUnitCost = 2.15,
                wastePct = 0.0,
                confidence = 0.85,
                source = LineSource.CALCULATOR,
                fromMeasuredScope = true
            )
        } else {
            lines += CalcLine(
                phase = targetPhase,
                trade = "carpenter",
                description = "${studNominal}x12 KD Bottom Plate Lumber",
                qty = bottomPlateBoards,
                unit = "ea",
                materialUnitCost = platePrice,
                wastePct = 0.0,
                confidence = 0.90,
                source = LineSource.CALCULATOR,
                fromMeasuredScope = true
            )
        }

        lines += CalcLine(
            phase = targetPhase,
            trade = "carpenter",
            description = if (doubleTopPlate) "${studNominal}x12 KD Double Top Plate Lumber" else "${studNominal}x12 KD Top Plate Lumber",
            qty = topPlateBoards,
            unit = "ea",
            materialUnitCost = platePrice,
            wastePct = 0.0,
            confidence = 0.90,
            source = LineSource.CALCULATOR,
            fromMeasuredScope = true
        )

        // 7. Wall Sheathing (OSB or Zip System, when sheathing is in scope)
        val sheathingInScope = combined.contains("sheath") || combined.contains("osb") || combined.contains("zip") || combined.contains("plywood")
        var sheathingSheets = 0.0
        if (sheathingInScope) {
            val wallAreaSqft = perimeterLf * wallHeightFt
            sheathingSheets = Math.ceil((wallAreaSqft * 1.05) / 32.0).coerceAtLeast(1.0)
            val isZip = combined.contains("zip")
            lines += CalcLine(
                phase = targetPhase,
                trade = "carpenter",
                description = if (isZip) "7/16 Zip System" else "7/16 in. x 4 ft. x 8 ft. OSB Wall Sheathing",
                qty = sheathingSheets,
                unit = "sheet",
                materialUnitCost = if (isZip) 45.00 else 16.50,
                wastePct = 0.0,
                confidence = 0.90,
                source = LineSource.CALCULATOR,
                fromMeasuredScope = true
            )
        }

        // 8. Scaled Framing Nails (16d) & Sheathing Nails (8d ring-shank)
        val framingNailLbs = Math.max(5.0, Math.ceil(perimeterLf * 0.05))
        lines += CalcLine(
            phase = targetPhase,
            trade = "carpenter",
            description = "3-1/2 in. 16d framing nails",
            qty = framingNailLbs,
            unit = "lbs",
            materialUnitCost = 3.25,
            wastePct = 0.0,
            confidence = 0.90,
            source = LineSource.CALCULATOR,
            fromMeasuredScope = true,
            packageKind = "nails_lbs"
        )
        if (sheathingSheets > 0.0) {
            val sheathingNailLbs = Math.max(5.0, Math.ceil(sheathingSheets * 0.25))
            lines += CalcLine(
                phase = targetPhase,
                trade = "carpenter",
                description = "8d ring-shank common sheathing nails",
                qty = sheathingNailLbs,
                unit = "lbs",
                materialUnitCost = 3.25,
                wastePct = 0.0,
                confidence = 0.90,
                source = LineSource.CALCULATOR,
                fromMeasuredScope = true,
                packageKind = "nails_lbs"
            )
        }

        return WallTakeoffResult(
            lines = lines,
            warnings = warnings,
            noPtSill = noPtSill,
            excludeHeaders = excludeHeaders,
            exteriorOnly = exteriorOnly
        )
    }
}
