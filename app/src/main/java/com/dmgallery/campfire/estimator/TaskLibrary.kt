package com.dmgallery.campfire.estimator

/**
 * @deprecated Legacy TaskLibrary deprecated on 2026-12-22 per ESTIMATOR_HANDOFF_FIX_SPEC Change 5.
 * Active production pipeline uses PhaseBreakdownEngine + ScopeCostCalculator.
 */
@Deprecated("Legacy TaskLibrary deprecated on 2026-12-22 per ESTIMATOR_HANDOFF_FIX_SPEC Change 5.")

data class MaterialDef(
    val costKey: String,
    val description: String,
    val qtyPerUnit: Double = 1.0,
    val unit: String = "ea",
    val fallbackPrice: Double,
    val wastePct: Double = 0.0,
    val confidence: Double = 0.85
)

data class TaskDef(
    val id: String,
    val phase: String,
    val trade: String,
    val label: String,
    val appliesWhen: (JobSpec, AnswerEffects) -> Boolean,
    val qty: (JobSpec, TakeoffInputs, AnswerEffects) -> Double,
    val unit: String,
    val hoursPerUnit: Double,
    val minHours: Double = 0.0,
    val materials: List<MaterialDef>
)

object TaskLibrary {

    /** Maps any raw trade/phase label to its canonical rate bucket using consistent substring rules. */
    fun canonicalTradeKey(trade: String): String {
        val t = trade.lowercase()
        return when {
            t.contains("mechanic") || t.contains("auto") -> "mechanic"
            t.contains("electric") -> "electrician"
            t.contains("plumb") -> "plumber"
            t.contains("fussy") || t.contains("refinish") -> "fussy"
            t.contains("roof") -> "roofer"
            t.contains("tile") -> "tile"
            t.contains("hvac") -> "hvac"
            t.contains("drywall") || t.contains("sheetrock") -> "drywall"
            t.contains("carpent") || t.contains("fram") || t.contains("wood") || t.contains("floor") ||
                t.contains("cabinet") || t.contains("trim") || t.contains("baseboard") ||
                t.contains("siding") || t.contains("log") || t.contains("fixture") ||
                t.contains("enclosure") || t.contains("window") || t.contains("door") -> "carpenter"
            t.contains("paint") || t.contains("stain") || t.contains("primer") -> "painter"
            t.contains("demo") || t.contains("haul") || t.contains("dump") || t.contains("clean") ||
                t.contains("site_prep") || t.contains("siteprep") || t == "laborer" -> "laborer"
            t.isBlank() || t == "general" || t == "labor" || t == "general_labor" || t == "unknown" -> "general"
            else -> "general"
        }
    }

    fun tradeRateKey(trade: String): String = "${TakeoffKeys.LABOR_RATE}.${canonicalTradeKey(trade)}"

    /**
     * Central labour rate table (Round Six). All estimator labour pricing routes through here.
     *  - $55.00/hr: low-skill (demo, cleanup, drywall, painting)
     *  - $67.50/hr: carpentry (framing, trim, flooring, siding, roofing, enclosure install)
     *  - $75.00/hr: plumbing, electrical, HVAC, tile, fussy work (cabinet refinishing)
     *  - $65.00/hr: general / unknown trade
     */
    fun defaultRateForCanonical(canonical: String): Double = when (canonical) {
        "mechanic" -> EstimatorDefaults.RATE_MECHANIC
        "electrician" -> EstimatorDefaults.RATE_ELECTRICIAN
        "plumber" -> EstimatorDefaults.RATE_PLUMBER
        "fussy" -> EstimatorDefaults.RATE_FUSSY
        "roofer" -> EstimatorDefaults.RATE_ROOFER
        "tile" -> EstimatorDefaults.RATE_TILE
        "hvac" -> EstimatorDefaults.RATE_HVAC
        "drywall" -> EstimatorDefaults.RATE_DRYWALL
        "painter" -> EstimatorDefaults.RATE_PAINTER
        "laborer" -> EstimatorDefaults.RATE_LABORER
        "carpenter" -> EstimatorDefaults.RATE_CARPENTER
        else -> EstimatorDefaults.RATE_GENERAL
    }

    fun rateForTrade(trade: String, effects: AnswerEffects = AnswerEffects()): Double {
        val canonical = canonicalTradeKey(trade)
        // 1. Per-trade override wins first (if > 0).
        effects.takeoff["${TakeoffKeys.LABOR_RATE}.$canonical"]?.takeIf { it > 0.0 }?.let { return it }
        // 2. Built-in central rate table
        return defaultRateForCanonical(canonical)
    }

    private val FUSSY_TASK_REGEX = Regex(
        """\b(?:cabinet\s+refinish\w*|refinish\w*\s+cabinet\w*|fussy|fine\s+finish\w*|custom\s+millwork)\b""",
        RegexOption.IGNORE_CASE
    )
    private val PLUMBING_TASK_REGEX = Regex(
        """\b(?:plumb\w*|drain\w*|valve\w*|pex|shutoff|p-trap|water\s+line\w*|supply\s+line\w*|faucet\w*|toilet\w*|water\s+heater)\b""",
        RegexOption.IGNORE_CASE
    )
    private val ELECTRICAL_TASK_REGEX = Regex(
        """\b(?:electr\w*|wir(?:e|ing)|outlets?|receptacles?|breakers?|panel\b|circuits?|gfci|switch(?:es)?|light\s+fixture\w*|ceiling\s+fan\w*)\b""",
        RegexOption.IGNORE_CASE
    )
    private val HVAC_TASK_REGEX = Regex(
        """\b(?:hvac|duct\w*|furnace|mini-split|heat\s+pump|exhaust\s+fan|vent\s+fan)\b""",
        RegexOption.IGNORE_CASE
    )
    private val TILE_TASK_REGEX = Regex(
        """\b(?:tile\w*|grout\w*|thinset|thin-set|kerdi|mortar)\b""",
        RegexOption.IGNORE_CASE
    )
    private val CARPENTRY_TASK_REGEX = Regex(
        """\b(?:carpent\w*|fram\w*|studs?|joists?|rafters?|beams?|ledger|sheath\w*|blocking|backing|trim|baseboard\w*|molding\w*|casing|flooring|lvp|vinyl\s+plank|hardwood|laminate|siding|roof\w*|shingle\w*|door\w*|window\w*|enclosure|shower\s+(?:stall|pan|base|surround)|cabinet\w*|vanity|deck\w*|railing\w*|baluster\w*|posts?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val DRYWALL_TASK_REGEX = Regex(
        """\b(?:drywall|sheetrock|greenboard|backer\s*board|cement\s+board|joint\s+compound|spackle|mud\b)\b""",
        RegexOption.IGNORE_CASE
    )
    private val PAINT_TASK_REGEX = Regex(
        """\b(?:paint\w*|primer|prime\b|priming|stain\w*|finish\s+coat)\b""",
        RegexOption.IGNORE_CASE
    )
    private val LOW_SKILL_TASK_REGEX = Regex(
        """\b(?:demo\w*|tear\s+out|rip\s+out|remove\b|removing|haul\w*|dispos\w*|dump\w*|clean\w*|sweep\w*|vacuum\w*|protect\w*|ram\s+board|dust\s+barrier|walkthrough)\b""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Resolves canonical trade key for a specific task.
     * Ordering rules (Round Six):
     *  1. Explicit specialist trade on the task (plumber/electrician/hvac/tile/fussy/mechanic)
     *     is never overridden by demo/paint/drywall/carpentry words in the description.
     *  2. Fussy / cabinet refinishing is checked before generic cabinet/carpentry work.
     *  3. Plumbing/electrical/HVAC/tile keywords beat carpentry keywords in the same task.
     *  4. Carpentry beats low-skill keywords unless the task has an explicit low-skill trade.
     *  5. Falls back to phaseId if recognized, else "general" ($65/hr).
     */
    fun canonicalTradeForTask(item: ScopeTaskItem, phaseId: String = ""): String {
        val explicitTrade = item.trade.trim().lowercase()
        val desc = item.description

        // 1. Explicit specialist trade on task always wins (even if desc says "demo old pipe" or "patch around valve")
        when {
            explicitTrade.contains("mechanic") || explicitTrade.contains("auto") -> return "mechanic"
            explicitTrade.contains("electr") -> return "electrician"
            explicitTrade.contains("plumb") -> return "plumber"
            explicitTrade.contains("hvac") -> return "hvac"
            explicitTrade.contains("tile") -> return "tile"
            explicitTrade.contains("fussy") || explicitTrade.contains("refinish") -> return "fussy"
        }

        // 2. Fussy work (e.g. cabinet refinishing) before generic cabinet/carpentry
        if (FUSSY_TASK_REGEX.containsMatchIn(desc)) return "fussy"

        // 3. Explicit non-generic trade on task (carpentry, drywall, paint, demo/cleanup)
        when {
            explicitTrade.contains("carpent") || explicitTrade.contains("fram") ||
                explicitTrade.contains("wood") || explicitTrade.contains("floor") ||
                explicitTrade.contains("siding") || explicitTrade.contains("roof") ||
                explicitTrade.contains("trim") || explicitTrade.contains("window") ||
                explicitTrade.contains("door") -> {
                // Unless the task description itself is clearly plumbing/electrical/HVAC/tile
                if (PLUMBING_TASK_REGEX.containsMatchIn(desc)) return "plumber"
                if (ELECTRICAL_TASK_REGEX.containsMatchIn(desc)) return "electrician"
                if (HVAC_TASK_REGEX.containsMatchIn(desc)) return "hvac"
                if (TILE_TASK_REGEX.containsMatchIn(desc)) return "tile"
                return if (explicitTrade.contains("roof")) "roofer" else "carpenter"
            }
            explicitTrade.contains("drywall") || explicitTrade.contains("sheetrock") -> return "drywall"
            explicitTrade.contains("paint") -> return "painter"
            explicitTrade.contains("demo") || explicitTrade.contains("clean") ||
                explicitTrade.contains("haul") || explicitTrade.contains("dump") -> return "laborer"
        }

        // 4. Task description work-type detection (when trade is general/labor/fixtures/blank/unfamiliar)
        return when {
            PLUMBING_TASK_REGEX.containsMatchIn(desc) -> "plumber"
            ELECTRICAL_TASK_REGEX.containsMatchIn(desc) -> "electrician"
            HVAC_TASK_REGEX.containsMatchIn(desc) -> "hvac"
            TILE_TASK_REGEX.containsMatchIn(desc) -> "tile"
            DRYWALL_TASK_REGEX.containsMatchIn(desc) -> "drywall"
            PAINT_TASK_REGEX.containsMatchIn(desc) -> "painter"
            CARPENTRY_TASK_REGEX.containsMatchIn(desc) -> "carpenter"
            LOW_SKILL_TASK_REGEX.containsMatchIn(desc) -> "laborer"
            // 5. Fallback to phaseId if it is a known trade phase
            phaseId.isNotBlank() -> {
                val p = phaseId.lowercase()
                when {
                    p == Phases.PLUMBING || p.contains("plumb") -> "plumber"
                    p == Phases.ELECTRICAL || p.contains("electr") -> "electrician"
                    p == Phases.HVAC || p.contains("hvac") -> "hvac"
                    p == Phases.DRYWALL || p.contains("drywall") -> "drywall"
                    p == Phases.PAINT || p.contains("paint") -> "painter"
                    p == Phases.DEMO || p == Phases.CLEANUP || p == Phases.SITEPREP ||
                        p.contains("demo") || p.contains("clean") || p.contains("site_prep") -> "laborer"
                    p == Phases.FRAMING || p == Phases.FINISH_CARPENTRY || p == Phases.FLOORING ||
                        p == Phases.SIDING || p == Phases.ROOFING || p == Phases.WINDOWS_DOORS ||
                        p == Phases.FIXTURES || p.contains("carpent") || p.contains("fram") ||
                        p.contains("enclosure") || p.contains("shower") || p.contains("fixture") -> "carpenter"
                    else -> "general"
                }
            }
            else -> "general"
        }
    }

    fun rateForTask(item: ScopeTaskItem, phaseId: String = "", effects: AnswerEffects = AnswerEffects()): Double {
        val canonical = canonicalTradeForTask(item, phaseId)
        return rateForTrade(canonical, effects)
    }

    val tasks: List<TaskDef> = listOf(
        // ── 1. Shower drain relocation ──
        TaskDef(
            id = "relocate_shower_drain",
            phase = Phases.PLUMBING,
            trade = "plumber",
            label = "Relocate Shower Drain & Vent Piping",
            appliesWhen = { spec, effects ->
                val drain = spec.item("shower.drain")
                val isRelocate = drain?.note?.contains("relocate", ignoreCase = true) == true ||
                    (drain?.action == WorkAction.REPLACE && spec.raw.contains("relocat", ignoreCase = true)) ||
                    effects.flags["drain_relocate"] == true
                isRelocate
            },
            qty = { _, _, _ -> 1.0 },
            unit = "lot",
            hoursPerUnit = 10.0,
            minHours = 10.0,
            materials = listOf(
                MaterialDef(
                    costKey = "plumb.drain_relocate_kit",
                    description = "Drain & vent line relocation piping (PVC/ABS fittings & hangers)",
                    qtyPerUnit = 1.0,
                    unit = "lot",
                    fallbackPrice = 95.0,
                    wastePct = 0.05
                ),
                MaterialDef(
                    costKey = "plumb.drain_assembly",
                    description = "Shower drain assembly & PEX supply / PVC drain tie-in",
                    qtyPerUnit = 1.0,
                    unit = "lot",
                    fallbackPrice = 65.0,
                    wastePct = 0.05
                )
            )
        ),

        // ── 2. Shower valve retrofit / keep existing valve ──
        TaskDef(
            id = "install_trim_kit_only",
            phase = Phases.PLUMBING,
            trade = "plumber",
            label = "Shower Trim Kit & Retrofit to Existing Valve",
            appliesWhen = { spec, effects ->
                val valve = spec.item("shower.valve")
                valve?.action == WorkAction.KEEP || effects.flags["keep_valve"] == true
            },
            qty = { _, _, _ -> 1.0 },
            unit = "ea",
            hoursPerUnit = 2.0,
            minHours = 2.0,
            materials = listOf(
                MaterialDef(
                    costKey = "plumb.shower_trim_retrofit",
                    description = "Shower trim kit & high-pressure showerhead (retrofit to existing valve)",
                    qtyPerUnit = 1.0,
                    unit = "ea",
                    fallbackPrice = 85.0
                )
            )
        ),

        // ── 3. Replace shower valve (new mixing valve body) ──
        TaskDef(
            id = "replace_shower_valve",
            phase = Phases.PLUMBING,
            trade = "plumber",
            label = "Shower Mixing Valve Replacement & Rough-In",
            appliesWhen = { spec, effects ->
                val valve = spec.item("shower.valve")
                val isKeep = valve?.action == WorkAction.KEEP || effects.flags["keep_valve"] == true
                !isKeep && (valve?.action == WorkAction.REPLACE || valve?.action == WorkAction.NEW || effects.forcePhases.contains(Phases.PLUMBING))
            },
            qty = { _, _, _ -> 1.0 },
            unit = "ea",
            hoursPerUnit = 6.0,
            minHours = 6.0,
            materials = listOf(
                MaterialDef(
                    costKey = "plumb.valve_body",
                    description = "Shower pressure-balanced valve body, cartridge & trim kit",
                    qtyPerUnit = 1.0,
                    unit = "ea",
                    fallbackPrice = 185.0
                ),
                MaterialDef(
                    costKey = "plumb.drain_assembly",
                    description = "Shower drain assembly & PEX supply / PVC drain tie-in",
                    qtyPerUnit = 1.0,
                    unit = "lot",
                    fallbackPrice = 65.0,
                    wastePct = 0.05
                )
            )
        ),

        // ── 4. Set client-supplied shower unit ──
        TaskDef(
            id = "set_client_supplied_shower",
            phase = Phases.FIXTURES,
            trade = "carpenter",
            label = "Install Client-Supplied Shower Stall & Enclosure",
            appliesWhen = { spec, effects ->
                val shower = spec.item("shower.unit")
                shower?.supplier == Supplier.CLIENT ||
                    effects.flags["homeowner_supplies_shower"] == true ||
                    effects.flags["customer_supplied_fixtures"] == true
            },
            qty = { _, _, _ -> 1.0 },
            unit = "ea",
            hoursPerUnit = 8.0,
            minHours = 8.0,
            materials = listOf(
                MaterialDef(
                    costKey = "fixture.shower_client_supplied",
                    description = "Multi-piece acrylic/fiberglass shower stall & base unit (Customer-supplied)",
                    qtyPerUnit = 1.0,
                    unit = "ea",
                    fallbackPrice = 0.0,
                    confidence = 1.0
                ),
                MaterialDef(
                    costKey = "fixture.shower_sealant_hardware",
                    description = "Shower door assembly hardware & 100% silicone sealant",
                    qtyPerUnit = 1.0,
                    unit = "lot",
                    fallbackPrice = 55.0
                )
            )
        ),

        // ── 5. Set contractor-supplied shower unit ──
        TaskDef(
            id = "set_contractor_supplied_shower",
            phase = Phases.FIXTURES,
            trade = "carpenter",
            label = "Furnish & Install Multi-Piece Shower Stall & Enclosure",
            appliesWhen = { spec, effects ->
                val shower = spec.item("shower.unit")
                val isClient = shower?.supplier == Supplier.CLIENT ||
                    effects.flags["homeowner_supplies_shower"] == true ||
                    effects.flags["customer_supplied_fixtures"] == true
                !isClient && (shower != null && shower.action != WorkAction.KEEP)
            },
            qty = { _, _, _ -> 1.0 },
            unit = "ea",
            hoursPerUnit = 8.0,
            minHours = 8.0,
            materials = listOf(
                MaterialDef(
                    costKey = "fixture.shower_stall",
                    description = "Multi-piece acrylic/fiberglass shower stall & base unit",
                    qtyPerUnit = 1.0,
                    unit = "ea",
                    fallbackPrice = 690.0
                ),
                MaterialDef(
                    costKey = "fixture.shower_hardware",
                    description = "Shower door assembly hardware & 100% silicone sealant",
                    qtyPerUnit = 1.0,
                    unit = "lot",
                    fallbackPrice = 201.0
                )
            )
        ),

        // ── 6. Drywall patching & substrate ──
        TaskDef(
            id = "patch_drywall_sqft",
            phase = Phases.DRYWALL,
            trade = "drywall",
            label = "Moisture-Resistant Drywall & Patching",
            appliesWhen = { spec, effects ->
                spec.item("drywall.patch") != null ||
                    effects.takeoff.containsKey(TakeoffKeys.DRYWALL_SQFT) ||
                    effects.flags["substrate_greenboard"] == true ||
                    effects.flags["substrate_drywall"] == true
            },
            qty = { spec, inputs, effects ->
                spec.item("drywall.patch")?.qty
                    ?: effects.takeoff[TakeoffKeys.DRYWALL_SQFT]
                    ?: if (inputs.has(TakeoffKeys.DRYWALL_SQFT)) inputs.v(TakeoffKeys.DRYWALL_SQFT)
                    else 60.0
            },
            unit = "sqft",
            hoursPerUnit = EstimatorDefaults.LABOR_DRYWALL_PER_SQFT * 3.5,
            minHours = 4.0,
            materials = listOf(
                MaterialDef(
                    costKey = "drywall.greenboard",
                    description = "1/2\" Moisture-resistant drywall (greenboard) 4'x8'",
                    qtyPerUnit = 1.0 / EstimatorDefaults.DRYWALL_SHEET_SQFT,
                    unit = "sheet",
                    fallbackPrice = 16.50,
                    wastePct = 0.05
                ),
                MaterialDef(
                    costKey = "drywall.mud",
                    description = "Drywall patching compound & joint mud (4.5 gal pail)",
                    qtyPerUnit = 1.0 / 120.0,
                    unit = "pail",
                    fallbackPrice = 22.50
                ),
                MaterialDef(
                    costKey = "drywall.screws_tape",
                    description = "Drywall joint tape & 1-1/4\" coarse drywall screws (5 lb box)",
                    qtyPerUnit = 1.0 / 120.0,
                    unit = "box",
                    fallbackPrice = 24.00
                )
            )
        ),

        // ── 7. Prime & paint walls ──
        TaskDef(
            id = "prime_and_paint_sqft",
            phase = Phases.PAINT,
            trade = "painter",
            label = "Bathroom Painting & Wall Prep",
            appliesWhen = { spec, effects ->
                spec.item("paint.walls") != null ||
                    effects.takeoff.containsKey(TakeoffKeys.PAINT_SQFT) ||
                    effects.flags["paint"] == true ||
                    effects.forcePhases.contains(Phases.PAINT)
            },
            qty = { spec, inputs, effects ->
                spec.item("paint.walls")?.qty
                    ?: effects.takeoff[TakeoffKeys.PAINT_SQFT]
                    ?: if (inputs.has(TakeoffKeys.PAINT_SQFT)) inputs.v(TakeoffKeys.PAINT_SQFT)
                    else 180.0
            },
            unit = "sqft",
            hoursPerUnit = EstimatorDefaults.LABOR_PAINT_PER_SQFT * 1.3,
            minHours = 3.0,
            materials = listOf(
                MaterialDef(
                    costKey = "paint.mildew_resistant",
                    description = "Mildew-resistant bathroom paint & primer (1 gal)",
                    qtyPerUnit = 1.0 / 350.0,
                    unit = "gal",
                    fallbackPrice = 58.00
                ),
                MaterialDef(
                    costKey = "paint.prep_kit",
                    description = "Painter's tape, plastic drop cloths & roller kit",
                    qtyPerUnit = 1.0 / 200.0,
                    unit = "lot",
                    fallbackPrice = 24.00
                )
            )
        ),

        // ── 8. Shower demo & disposal ──
        TaskDef(
            id = "selective_shower_demo",
            phase = Phases.DEMO,
            trade = "laborer",
            label = "Selective Demo of Existing Shower Stall",
            appliesWhen = { spec, effects ->
                val shower = spec.item("shower.unit")
                (shower != null && (shower.action == WorkAction.REPLACE || shower.action == WorkAction.REMOVE)) ||
                    effects.forcePhases.contains(Phases.DEMO)
            },
            qty = { _, _, _ -> 1.0 },
            unit = "ea",
            hoursPerUnit = 6.0,
            minHours = 6.0,
            materials = listOf(
                MaterialDef(
                    costKey = "demo.bags",
                    description = "Heavy-duty contractor clean-up bags",
                    qtyPerUnit = 1.0,
                    unit = "box",
                    fallbackPrice = 45.0
                )
            )
        ),

        // ── 9. Floor & site protection ──
        TaskDef(
            id = "floor_site_protection",
            phase = Phases.SITEPREP,
            trade = "laborer",
            label = "Site Prep & Floor Protection",
            appliesWhen = { spec, effects ->
                effects.flags["floor_protection"] == true ||
                    spec.item("site.protection") != null ||
                    spec.raw.contains("bath", ignoreCase = true) ||
                    spec.raw.contains("shower", ignoreCase = true)
            },
            qty = { _, _, _ -> 1.0 },
            unit = "lot",
            hoursPerUnit = 2.0,
            minHours = 2.0,
            materials = listOf(
                MaterialDef(
                    costKey = "siteprep.ram_board",
                    description = "Heavy-duty floor runner (Ram Board), tape & poly dust barrier",
                    qtyPerUnit = 1.0,
                    unit = "lot",
                    fallbackPrice = 55.0
                )
            )
        )
    )

    /**
     * Executes task selection against the JobSpec, TakeoffInputs and AnswerEffects.
     * For any phases in [phasesInScope] that do not match a TaskDef, falls back to
     * [Calculators.forPhase] to preserve backward compatibility.
     */
    fun computeLines(
        spec: JobSpec,
        inputs: TakeoffInputs,
        effects: AnswerEffects,
        phasesInScope: Set<String>
    ): List<CalcLine> {
        val out = mutableListOf<CalcLine>()
        val coveredPhases = mutableSetOf<String>()

        for (task in tasks) {
            if (task.appliesWhen(spec, effects)) {
                val qty = task.qty(spec, inputs, effects)
                if (qty <= 0.0) continue
                coveredPhases.add(task.phase)

                val rate = rateForTrade(task.trade, effects)
                val isMaterialOnly = effects.flags["material_only"] == true
                val isLaborOnly = effects.flags["labor_only"] == true

                val laborHours = (qty * task.hoursPerUnit).coerceAtLeast(task.minHours)
                if (!isMaterialOnly && laborHours > 0.0) {
                    out += CalcLine(
                        phase = task.phase,
                        trade = task.trade,
                        description = "${task.label} Labor",
                        qty = laborHours,
                        unit = "HRS",
                        materialUnitCost = 0.0,
                        laborUnitCost = rate,
                        wastePct = 0.0,
                        confidence = 0.95
                    )
                }

                if (!isLaborOnly) {
                    for (mat in task.materials) {
                        val mQty = Math.ceil(qty * mat.qtyPerUnit).coerceAtLeast(1.0)
                        out += CalcLine(
                            phase = task.phase,
                            trade = task.trade,
                            description = mat.description,
                            qty = mQty,
                            unit = mat.unit,
                            materialUnitCost = mat.fallbackPrice,
                            laborUnitCost = 0.0,
                            wastePct = mat.wastePct,
                            confidence = mat.confidence
                        )
                    }
                }
            }
        }

        // Fallback for phases in scope that had no matching task
        val uncovered = phasesInScope - coveredPhases
        for (phase in uncovered) {
            val calc = Calculators.forPhase(phase) ?: continue
            out += calc.compute(inputs, effects)
        }

        return out
    }
}
