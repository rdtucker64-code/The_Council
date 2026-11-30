package com.dmgallery.campfire.estimator

/**
 * STRUCTURAL ASSEMBLIES — BILL OF MATERIALS, NOT SQUARE FOOTAGE
 * ─────────────────────────────────────────────────────────────────────────────
 * A lean-to is not a "cost per square foot of framing" job. It is a specific
 * assembly: a 3-ply 2x8 beam on two 4x4 posts on deck blocks, 2x8 rafters at 16"
 * on centre, fastened with Simpson hardware. Pricing it per sqft is how you end
 * up with a number that's wrong by an order of magnitude.
 *
 * So when the brief describes a structure by its members, this module:
 *   1. parses the members out of the text deterministically
 *   2. builds a real bill of materials from them
 *   3. skips the abstract per-sqft calculators entirely
 *
 * The parsing is regex, not a model call. That is deliberate: the LLM already
 * failed to extract "10 feet wide" and "6 feet out" from a clean brief. A
 * deterministic parser cannot regress, costs nothing, and is auditable.
 *
 * A side benefit: because this runs on the brief, it works with no model loaded
 * at all.
 */

data class AssemblySpec(
    /** e.g. "lean_to", "deck", "shed_roof" */
    val kind: String,
    val label: String,
    /** Along the wall. */
    val widthFt: Double = 0.0,
    /** Out from the wall. */
    val projectionFt: Double = 0.0,
    /** Post height, defaults conservatively. */
    val heightFt: Double = 8.0,
    val rafterSize: String = "2x8",
    val rafterSpacingIn: Double = 16.0,
    val beamSize: String = "2x8",
    val beamPlies: Int = 3,
    val postSize: String = "4x4",
    val postCount: Int = 3,
    val footing: String = "deck_block",
    val includesHardware: Boolean = true,
    val againstExistingWall: Boolean = true,
    val sheathingDesc: String = "5/8 In. X 4 Ft. X 8 Ft. Cdx Exterior-glue Plywood Sheathing",
    val lumberGradeDesc: String = "#2 Pressure-treated",
    val lumberGradeMultiplier: Double = 1.0,
    val hardwareDesc: String = "Galvanized",
    val hardwareMultiplier: Double = 1.0,
    val durationDays: Double = 2.0,
    /** Explicit "no X" exclusions, lowercase phase ids or material words. */
    val exclusions: Set<String> = emptySet()
) {
    val areaSqft: Double get() = widthFt * projectionFt
    val usable: Boolean get() = widthFt > 0.0 && projectionFt > 0.0
}

object BriefSpecParser {

    private val NUMBER_WORDS = mapOf(
        "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0,
        "six" to 6.0, "seven" to 7.0, "eight" to 8.0, "nine" to 9.0, "ten" to 10.0,
        "eleven" to 11.0, "twelve" to 12.0
    )

    /** "10 feet wide", "10ft wide", "10' wide", "ten feet wide" */
    private val DIM_WIDE = Regex(
        """(\d+(?:\.\d+)?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)\s*(?:feet|foot|ft|')\s*(?:wide|across|long)""",
        RegexOption.IGNORE_CASE
    )

    /** "6 feet out", "6ft out from", "extends 6 ft", "6 foot overhang" */
    private val DIM_OUT = Regex(
        """(\d+(?:\.\d+)?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)\s*(?:feet|foot|ft|')\s*(?:out|over|deep|projection|projecting|from)""",
        RegexOption.IGNORE_CASE
    )

    /** "6x10", "10x6", "6'x10'", "6ft by 10ft", "6 by 10" */
    private val DIM_PAIR = Regex(
        """(\d+(?:\.\d+)?)\s*(?:'|ft|foot|feet)?\s*(?:[xX×*]|by)\s*(\d+(?:\.\d+)?)\s*(?:'|ft|foot|feet)?""",
        RegexOption.IGNORE_CASE
    )

    /** "extending 6 feet", "projecting 6'" */
    private val EXTENDING = Regex(
        """(?:extend(?:ing|s)?|project(?:ing|s)?|out\s+from|comes\s+out)\s*(?:about\s*)?(\d+(?:\.\d+)?)\s*(?:feet|foot|ft|')""",
        RegexOption.IGNORE_CASE
    )

    /** "N ply 2x8 beam" */
    private val BEAM_PLY = Regex(
        """(\d+|one|two|three|four|double|triple|quad)\s*(?:-|\s)?ply\s*(?:of\s*)?(\d)\s*[xX×]\s*(\d+)""",
        RegexOption.IGNORE_CASE
    )

    /** bare "2x8 beam" with no ply count */
    private val BEAM_PLAIN = Regex(
        """(\d)\s*[xX×]\s*(\d+)\s*(?:beam|header|ledger)""",
        RegexOption.IGNORE_CASE
    )

    /** "2x8 rafters" */
    private val RAFTER = Regex(
        """(\d)\s*[xX×]\s*(\d+)\s*(?:rafters?|rafter\s*size)""",
        RegexOption.IGNORE_CASE
    )

    /** "(2) 4x4 posts", "two 4x4 posts", "4x4 posts" */
    private val POSTS = Regex(
        """(?:\(?\s*(\d+|one|two|three|four|five|six)\s*\)?\s*)?(\d)\s*[xX×]\s*(\d+)\s*(?:posts?|columns?|legs?)""",
        RegexOption.IGNORE_CASE
    )

    /** "2 deck blocks", "two footings", "2 posts", "3 pier blocks" */
    private val FOOTING_COUNT = Regex(
        """(\d+|one|two|three|four|five|six)\s*(?:deck\s*blocks?|pier\s*blocks?|post\s*bases?|footings?|piers?|posts?|columns?)""",
        RegexOption.IGNORE_CASE
    )

    /** "16 inch on center", "16 oc", "24" oc" */
    private val SPACING = Regex(
        """(\d+)\s*(?:inch|in|"|”)?\s*(?:on\s*cent(?:er|re)?|o\.?c\.?)""",
        RegexOption.IGNORE_CASE
    )

    private val DECK_BLOCK = Regex("""deck\s*block|pier\s*block|post\s*base""", RegexOption.IGNORE_CASE)
    private val CONCRETE_FOOTING = Regex("""footing|concrete|sonotube|poured|sono\s*tube""", RegexOption.IGNORE_CASE)
    private val HARDWARE = Regex("""simpson|hurricane\s*tie|joist\s*hanger|hanger|hardware|strong\s*tie|ledger\s*lock""", RegexOption.IGNORE_CASE)
    private val BARN_WALL = Regex("""barn|existing\s*wall|against\s*(?:the\s*)?(?:wall|house|building)|attached\s*to""", RegexOption.IGNORE_CASE)

    /** Explicit exclusions. Matched against a normalised exclusion phrase list. */
    private val EXCLUSION = Regex(
        """\b(?:no|without|don'?t|do\s+not|not\s+doing|excluding|exclude|skip|omit)\s+([a-z][a-z\s/&-]{2,40})""",
        RegexOption.IGNORE_CASE
    )

    private val LEAN_TO = Regex("""lean\s*-?\s*to|carport|car\s*port|shed\s*roof|porch\s*roof|covered\s*patio""", RegexOption.IGNORE_CASE)
    private val DECK = Regex("""\bdeck\b""", RegexOption.IGNORE_CASE)

    private fun num(s: String?): Double? {
        if (s == null) return null
        s.trim().lowercase().let { if (NUMBER_WORDS.containsKey(it)) return NUMBER_WORDS[it] }
        return s.trim().toDoubleOrNull()
    }

    /**
     * Extracts exclusions as a set of normalised material words.
     * "no roofing" → {"roofing"}; "no plumbing or electrical" → {"plumbing","electrical"}.
     */
    fun exclusions(brief: String): Set<String> {
        val out = mutableSetOf<String>()
        EXCLUSION.findAll(brief).forEach { m ->
            val phrase = m.groupValues[1].lowercase()
            // Split on "or"/"and"/commas so one clause can exclude several trades.
            phrase.split(Regex("""\s+or\s+|\s+and\s+|,|/"""))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { token ->
                    out += token
                    // Also record a canonical trade/phase if the token implies one.
                    DeterministicScope.phaseForWord(token)?.let { out += it }
                }
        }
        // A bare "no roofing" should also suppress anything roof-material shaped.
        if (out.any { it.contains("roof") }) out += setOf("roofing", "shingle", "shingles", "underlayment", "tear-off", "tearoff")
        return out
    }

    fun parse(
        brief: String,
        inputs: TakeoffInputs? = null,
        answerEffects: AnswerEffects? = null
    ): AssemblySpec? {
        val text = brief.replace(Regex("\\s+"), " ")
        val isLeanTo = LEAN_TO.containsMatchIn(text) ||
            text.contains("lean to", ignoreCase = true) ||
            text.contains("lean-to", ignoreCase = true)
        val isDeck = DECK.containsMatchIn(text) && !isLeanTo

        if (!isLeanTo && !isDeck) {
            // Still return a spec if it describes structural members, so calibration
            // can proceed — but without a recognised kind the caller ignores it.
            if (!BEAM_PLY.containsMatchIn(text) && !POSTS.containsMatchIn(text)) return null
        }

        var width = DIM_WIDE.find(text)?.let { num(it.groupValues[1]) }
        var out = DIM_OUT.find(text)?.let { num(it.groupValues[1]) }
            ?: EXTENDING.find(text)?.let { num(it.groupValues[1]) }

        if (width == null || out == null) {
            val pairMatch = DIM_PAIR.find(text)
            if (pairMatch != null) {
                val d1 = pairMatch.groupValues[1].toDoubleOrNull()
                val d2 = pairMatch.groupValues[2].toDoubleOrNull()
                if (d1 != null && d2 != null) {
                    if (out == null) out = minOf(d1, d2)
                    if (width == null) width = maxOf(d1, d2)
                }
            }
        }

        // Check answerEffects for dimensions
        if (width == null || out == null) {
            val ansWidth = answerEffects?.takeoff?.get(TakeoffKeys.ROOM_LENGTH_FT)
            val ansOut = answerEffects?.takeoff?.get(TakeoffKeys.ROOM_WIDTH_FT)
            if (ansWidth != null && ansWidth > 0.0) width = ansWidth
            if (ansOut != null && ansOut > 0.0) out = ansOut
        }

        // Check inputs for dimensions
        if (width == null || out == null) {
            val inWidth = inputs?.v(TakeoffKeys.ROOM_LENGTH_FT)
            val inOut = inputs?.v(TakeoffKeys.ROOM_WIDTH_FT)
            if (inWidth != null && inWidth > 0.0) width = inWidth
            if (inOut != null && inOut > 0.0) out = inOut
        }

        // Default standard dimensions if not explicitly given
        if (width == null || width <= 0.0) {
            width = if (isLeanTo) 10.0 else if (isDeck) 12.0 else 10.0
        }
        if (out == null || out <= 0.0) {
            out = if (isLeanTo) 6.0 else if (isDeck) 10.0 else 8.0
        }

        val beamPlies = PlyParser.pliesFor(text, "beam") ?: 2
        val beam = BEAM_PLY.find(text)
        val beamSize = beam?.let { "${it.groupValues[2]}x${it.groupValues[3]}" }
            ?: BEAM_PLAIN.find(text)?.let { "${it.groupValues[1]}x${it.groupValues[2]}" }
            ?: "2x8"

        val rafterSize = RAFTER.find(text)?.let { "${it.groupValues[1]}x${it.groupValues[2]}" } ?: beamSize

        val postMatch = POSTS.find(text)
        val footingMatch = FOOTING_COUNT.find(text)
        val postCount = num(postMatch?.groupValues?.get(1))?.toInt()
            ?: num(footingMatch?.groupValues?.get(1))?.toInt()
            ?: if (width >= 10.0) 3 else 2
        val postSize = postMatch?.let { "${it.groupValues[2]}x${it.groupValues[3]}" } ?: "4x4"

        val spacing = SPACING.find(text)?.groupValues?.get(1)?.toDoubleOrNull() ?: 16.0

        val footing = when {
            answerEffects?.flags?.get("concrete_pad") == true -> "pad"
            DECK_BLOCK.containsMatchIn(text) -> "deck_block"
            CONCRETE_FOOTING.containsMatchIn(text) -> "concrete"
            else -> "deck_block"
        }

        val kind = when {
            isLeanTo -> "lean_to"
            isDeck -> "deck"
            else -> "structure"
        }

        val sheathingDesc = when {
            text.contains("1/2", true) -> "1/2 In. X 4 Ft. X 8 Ft. Cdx Exterior-glue Plywood Sheathing"
            text.contains("3/4", true) -> "3/4 In. X 4 Ft. X 8 Ft. Cdx Exterior-glue Plywood Sheathing"
            text.contains("osb", true) -> "7/16 In. X 4 Ft. X 8 Ft. Osb Sheathing"
            else -> "5/8 In. X 4 Ft. X 8 Ft. Cdx Exterior-glue Plywood Sheathing"
        }

        // Lumber grade from answerEffects
        val (lumberGradeDesc, lumberMultiplier) = when {
            answerEffects?.flags?.get("lum_select") == true || text.contains("select structural", true) ->
                Pair("Select Structural Pressure-treated", 1.35)
            answerEffects?.flags?.get("lum_no1") == true || text.contains("kiln", true) || text.contains("kdat", true) ->
                Pair("Kiln-dried #1 Pressure-treated", 1.20)
            else ->
                Pair("#2 Pressure-treated", 1.0)
        }

        // Hardware from answerEffects
        val (hardwareDesc, hardwareMultiplier) = when {
            answerEffects?.flags?.get("hardware_stainless") == true || text.contains("stainless", true) ->
                Pair("Stainless Steel", 1.50)
            answerEffects?.flags?.get("hardware_zinc") == true || text.contains("zinc", true) ->
                Pair("Zinc-plated", 0.90)
            else ->
                Pair("Galvanized", 1.0)
        }

        val durationDays = answerEffects?.takeoff?.get(TakeoffKeys.DURATION_DAYS) ?: 2.0
        val excl = exclusions(brief) + (answerEffects?.excludePhases ?: emptySet())

        return AssemblySpec(
            kind = kind,
            label = when (kind) {
                "lean_to" -> "Lean-to Roof"
                "deck" -> "Deck"
                else -> "Structure"
            },
            widthFt = width,
            projectionFt = out,
            heightFt = answerEffects?.takeoff?.get(TakeoffKeys.ROOM_HEIGHT_FT) ?: 8.0,
            rafterSize = rafterSize,
            rafterSpacingIn = spacing,
            beamSize = beamSize,
            beamPlies = beamPlies.coerceAtLeast(1),
            postSize = postSize,
            postCount = postCount.coerceAtLeast(2),
            footing = footing,
            includesHardware = !excl.contains("hardware") && !excl.contains("connectors"),
            againstExistingWall = BARN_WALL.containsMatchIn(text) || isLeanTo,
            sheathingDesc = sheathingDesc,
            lumberGradeDesc = lumberGradeDesc,
            lumberGradeMultiplier = lumberMultiplier,
            hardwareDesc = hardwareDesc,
            hardwareMultiplier = hardwareMultiplier,
            durationDays = durationDays,
            exclusions = excl
        )
    }
}

/**
 * Builds the bill of materials. Every quantity is derived from the parsed
 * dimensions — matching trade-level granularity from professional estimators.
 */
object AssemblyCalculator {

    private fun stockLength(neededFt: Double): Int = when {
        neededFt <= 8.0 -> 8
        neededFt <= 10.0 -> 10
        neededFt <= 12.0 -> 12
        neededFt <= 16.0 -> 16
        else -> 16
    }

    fun compute(
        spec: AssemblySpec,
        inputs: TakeoffInputs,
        answerEffects: AnswerEffects = AnswerEffects()
    ): List<CalcLine> {
        if (!spec.usable) return emptyList()

        val out = mutableListOf<CalcLine>()
        val w = spec.widthFt
        val d = spec.projectionFt
        val excluded = spec.exclusions

        fun allowed(vararg words: String): Boolean =
            words.none { word -> excluded.any { it.contains(word) || word.contains(it) } }

        val isMaterialOnly = answerEffects.flags["material_only"] == true
        val isLaborOnly = answerEffects.flags["labor_only"] == true

        // ── 1. LABOR ITEM (Contractor duration and rate) ──────────────────────────
        if (!isMaterialOnly) {
            val durationDays = answerEffects.takeoff[TakeoffKeys.DURATION_DAYS] ?: spec.durationDays
            val laborHours = (durationDays * 8.0).coerceAtLeast(8.0)
            val laborRate = answerEffects.takeoff[TakeoffKeys.LABOR_RATE] ?: 65.0
            out += CalcLine(
                phase = Phases.FRAMING, trade = "carpenter",
                description = "${spec.label} Framing And Sheathing Labor",
                qty = laborHours, unit = "HRS",
                materialUnitCost = 0.0,
                laborUnitCost = laborRate,
                wastePct = 0.0,
                confidence = 0.95
            )
        }

        // ── 2. SITE PREPARATION & GROUND GRADING (Directly links answered questions) ─
        if (answerEffects.flags["grading"] == true && allowed("siteprep", "grading")) {
            if (!isMaterialOnly) {
                out += CalcLine(
                    phase = Phases.SITEPREP, trade = "laborer",
                    description = "Site Preparation & Ground Grading Under Footings",
                    qty = 4.0, unit = "HRS",
                    materialUnitCost = 0.0,
                    laborUnitCost = 65.0,
                    wastePct = 0.0,
                    confidence = 0.95
                )
            }
            if (!isLaborOnly) {
                out += CalcLine(
                    phase = Phases.SITEPREP, trade = "laborer",
                    description = "Coarse Leveling Sand & Base Gravel (0.5 Cu. Ft. Bag)",
                    qty = 4.0, unit = "BAG",
                    materialUnitCost = 5.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95
                )
            }
        }

        // ── 3. MATERIALS ────────────────────────────────────────────────────────────
        if (!isLaborOnly) {
            // Deck blocks & crushed gravel base
            if (spec.footing == "deck_block" && allowed("deck block", "footing")) {
                out += CalcLine(
                    phase = Phases.FRAMING, trade = "carpenter",
                    description = "Concrete Deck Block (approx. 10 In. X 10 In. X 8 In.)",
                    qty = spec.postCount.toDouble(), unit = "EA",
                    materialUnitCost = 11.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95
                )

                if (allowed("gravel", "base")) {
                    out += CalcLine(
                        phase = Phases.FRAMING, trade = "carpenter",
                        description = "All-purpose Crushed Gravel Base (0.5 Cu. Ft. Bag)",
                        qty = spec.postCount.toDouble(), unit = "BAG",
                        materialUnitCost = 5.50,
                        laborUnitCost = 0.0,
                        wastePct = 0.0,
                        confidence = 0.90
                    )
                }
            } else if (spec.footing == "pad") {
                out += CalcLine(
                    phase = Phases.FRAMING, trade = "carpenter",
                    description = "Heavy-Duty Galvanized Post Base Anchors with Concrete Wedge Anchors",
                    qty = spec.postCount.toDouble(), unit = "EA",
                    materialUnitCost = 14.50,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95
                )
            } else if (spec.footing == "concrete") {
                out += CalcLine(
                    phase = Phases.FOUNDATION, trade = "laborer",
                    description = "Concrete Footings, Formed & Poured",
                    qty = spec.postCount.toDouble(), unit = "EA",
                    materialUnitCost = 78.0,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.85
                )
            }

            // Posts (Timber)
            val postStock = stockLength(spec.heightFt)
            val postUnitCost = 11.18 * spec.lumberGradeMultiplier
            val postDesc = if (spec.lumberGradeMultiplier > 1.0) {
                "${spec.postSize.replace("x", " In. X ")} In. X ${postStock} Ft. ${spec.lumberGradeDesc} Ground Contact Timber"
            } else {
                "${spec.postSize.replace("x", " In. X ")} In. X ${postStock} Ft. #2 Ground Contact Pressure-treated Timber"
            }
            out += CalcLine(
                phase = Phases.FRAMING, trade = "carpenter",
                description = postDesc,
                qty = spec.postCount.toDouble(), unit = "PIECE",
                materialUnitCost = Math.round(postUnitCost * 100.0) / 100.0,
                laborUnitCost = 0.0,
                wastePct = 0.0,
                confidence = 0.95
            )

            // Beam & Ledger (Pressure-treated Lumber)
            val beamStock = stockLength(w)
            val beamTotalPieces = spec.beamPlies + (if (spec.againstExistingWall && allowed("ledger")) 1 else 0)
            val beamUnitCost = 21.08 * spec.lumberGradeMultiplier
            out += CalcLine(
                phase = Phases.FRAMING, trade = "carpenter",
                description = "${spec.beamSize.replace("x", " In. X ")} In. X ${beamStock} Ft. ${spec.lumberGradeDesc} Lumber",
                qty = beamTotalPieces.toDouble(), unit = "PIECE",
                materialUnitCost = Math.round(beamUnitCost * 100.0) / 100.0,
                laborUnitCost = 0.0,
                wastePct = 0.0,
                confidence = 0.95
            )

            // Rafters
            val rafterCount = Math.ceil(w * 12.0 / spec.rafterSpacingIn) + 1
            val rafterLenFt = d + 1.0
            val rafterStock = stockLength(rafterLenFt)
            val rafterUnitCost = 15.28 * spec.lumberGradeMultiplier
            out += CalcLine(
                phase = Phases.FRAMING, trade = "carpenter",
                description = "${spec.rafterSize.replace("x", " In. X ")} In. X ${rafterStock} Ft. ${spec.lumberGradeDesc} Lumber",
                qty = rafterCount, unit = "PIECE",
                materialUnitCost = Math.round(rafterUnitCost * 100.0) / 100.0,
                laborUnitCost = 0.0,
                wastePct = 0.0,
                confidence = 0.95
            )

            // Eave Fascia Board (Addresses rafter overhang / eave detail gap)
            if (allowed("fascia", "overhang", "trim")) {
                val fasciaUnitCost = 9.85 * spec.lumberGradeMultiplier
                out += CalcLine(
                    phase = Phases.FRAMING, trade = "carpenter",
                    description = "2 In. X 6 In. X ${beamStock} Ft. ${spec.lumberGradeDesc} Eave Fascia Board",
                    qty = 1.0, unit = "PIECE",
                    materialUnitCost = Math.round(fasciaUnitCost * 100.0) / 100.0,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95
                )
            }

            // Sheathing (Plywood)
            if (allowed("sheathing", "plywood", "osb")) {
                val roofArea = w * (d + 1.0)
                val sheathingSheets = Math.ceil(roofArea / 32.0).toInt() + 1
                out += CalcLine(
                    phase = Phases.FRAMING, trade = "carpenter",
                    description = spec.sheathingDesc,
                    qty = sheathingSheets.toDouble(), unit = "PIECE",
                    materialUnitCost = 42.97,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95
                )
            }

            // Hardware & Connectors (Simpson column caps, hurricane ties, lag screws, nails)
            if (spec.includesHardware && allowed("hardware", "connectors")) {
                // Post-to-beam column cap connectors
                val capUnitCost = 11.00 * spec.hardwareMultiplier
                out += CalcLine(
                    phase = Phases.FRAMING, trade = "carpenter",
                    description = "${spec.hardwareDesc} ${spec.postSize} Post-to-beam Column Cap Connector",
                    qty = spec.postCount.toDouble(), unit = "EA",
                    materialUnitCost = Math.round(capUnitCost * 100.0) / 100.0,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95
                )

                // Hurricane and rafter ties
                val tieCount = rafterCount * 2
                val tieUnitCost = 2.25 * spec.hardwareMultiplier
                out += CalcLine(
                    phase = Phases.FRAMING, trade = "carpenter",
                    description = "${spec.hardwareDesc} Hurricane And Rafter Framing Tie Connector",
                    qty = tieCount, unit = "EA",
                    materialUnitCost = Math.round(tieUnitCost * 100.0) / 100.0,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95
                )

                // Ledger connection fasteners (Addresses ledger connection question)
                if (spec.againstExistingWall && allowed("ledger")) {
                    when {
                        answerEffects.flags["ledger_through"] == true -> {
                            out += CalcLine(
                                phase = Phases.FRAMING, trade = "carpenter",
                                description = "1/2 In. X 8 In. Hot-dip Galvanized Carriage Bolts, Nuts & Washers (25-pack)",
                                qty = 1.0, unit = "BOX",
                                materialUnitCost = 32.00,
                                laborUnitCost = 0.0,
                                wastePct = 0.0,
                                confidence = 0.95
                            )
                        }
                        answerEffects.flags["ledger_masonry"] == true -> {
                            out += CalcLine(
                                phase = Phases.FRAMING, trade = "carpenter",
                                description = "1/2 In. X 5-1/2 In. Heavy-duty Concrete/Masonry Screw Anchors (25-pack)",
                                qty = 1.0, unit = "BOX",
                                materialUnitCost = 38.00,
                                laborUnitCost = 0.0,
                                wastePct = 0.0,
                                confidence = 0.95
                            )
                        }
                        else -> {
                            out += CalcLine(
                                phase = Phases.FRAMING, trade = "carpenter",
                                description = "1/2 In. X 5 In. Hot-dip Galvanized Hex-head Lag Screws And Washers (25-pack)",
                                qty = 1.0, unit = "BOX",
                                materialUnitCost = 24.00,
                                laborUnitCost = 0.0,
                                wastePct = 0.0,
                                confidence = 0.90
                            )
                        }
                    }

                    // Ledger flashing & waterproofing (Addresses ledger flashing gap)
                    out += CalcLine(
                        phase = Phases.FRAMING, trade = "carpenter",
                        description = "Galvanized Z-Flashing & Self-Adhering Ledger Flashing Tape (${beamStock} Ft. Run)",
                        qty = 1.0, unit = "LOT",
                        materialUnitCost = 24.50,
                        laborUnitCost = 0.0,
                        wastePct = 0.0,
                        confidence = 0.95
                    )
                }

                // Framing nails
                out += CalcLine(
                    phase = Phases.FRAMING, trade = "carpenter",
                    description = "3-1/2 In. 16d Hot-dip Galvanized Common Framing Nails (5 Lb. Box)",
                    qty = 1.0, unit = "BOX",
                    materialUnitCost = 28.00,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.90
                )

                // Ring-shank nails for sheathing (Addresses sheathing fastening gap)
                out += CalcLine(
                    phase = Phases.FRAMING, trade = "carpenter",
                    description = "2-1/2 In. 8d Hot-dip Galvanized Ring-shank Nails (5 Lb. Box)",
                    qty = 1.0, unit = "BOX",
                    materialUnitCost = 26.00,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.90
                )
            }

            // Tools & Equipment Rental (Addresses tools/equipment question)
            if (answerEffects.flags["equipment_rental"] == true && allowed("equipment", "rental")) {
                out += CalcLine(
                    phase = Phases.FRAMING, trade = "carpenter",
                    description = "Scaffolding & Framing Tool / Compressor Rental",
                    qty = 1.0, unit = "LOT",
                    materialUnitCost = 150.00,
                    laborUnitCost = 0.0,
                    wastePct = 0.0,
                    confidence = 0.95
                )
            }

            // Roofing covering & underlayment (Addresses roofing material gap)
            if (allowed("roofing", "covering")) {
                when {
                    answerEffects.flags["roof_metal"] == true || inputs.workContext.contains("metal roof", ignoreCase = true) -> {
                        out += CalcLine(
                            phase = Phases.ROOFING, trade = "roofer",
                            description = "Corrugated Galvalume Metal Roof Panels & Synthetic Underlayment",
                            qty = 1.0, unit = "LOT",
                            materialUnitCost = 220.00,
                            laborUnitCost = 0.0,
                            wastePct = 0.0,
                            confidence = 0.95
                        )
                    }
                    answerEffects.flags["roof_shingle"] == true -> {
                        out += CalcLine(
                            phase = Phases.ROOFING, trade = "roofer",
                            description = "Architectural Asphalt Shingles, Drip Edge & Synthetic Underlayment",
                            qty = 1.0, unit = "LOT",
                            materialUnitCost = 195.00,
                            laborUnitCost = 0.0,
                            wastePct = 0.0,
                            confidence = 0.95
                        )
                    }
                    answerEffects.flags["roof_poly"] == true -> {
                        out += CalcLine(
                            phase = Phases.ROOFING, trade = "roofer",
                            description = "Corrugated Polycarbonate Roof Panels & Fasteners",
                            qty = 1.0, unit = "LOT",
                            materialUnitCost = 165.00,
                            laborUnitCost = 0.0,
                            wastePct = 0.0,
                            confidence = 0.95
                        )
                    }
                }
            }
        }

        return out
    }

    /** Human-readable summary of what was parsed, for the review screen banner. */
    fun describe(spec: AssemblySpec): String = buildString {
        append("${spec.label}: ")
        append("${spec.widthFt.toInt()}' wide × ${spec.projectionFt.toInt()}' out")
        append(" · ${spec.beamPlies}-ply ${spec.beamSize} beam")
        append(" · ${spec.rafterSize} rafters @ ${spec.rafterSpacingIn.toInt()}\" OC")
        append(" · ${spec.postCount} × ${spec.postSize} posts on ")
        append(if (spec.footing == "deck_block") "deck blocks" else "concrete footings")
        if (spec.includesHardware) append(" · Simpson hardware")
        if (spec.exclusions.isNotEmpty()) {
            append(" · excluding ${spec.exclusions.filter { it.length > 3 }.joinToString(", ")}")
        }
    }
}
