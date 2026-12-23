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
            t.contains("roof") -> "roofer"
            t.contains("tile") -> "tile"
            t.contains("hvac") -> "hvac"
            t.contains("drywall") -> "drywall"
            t.contains("carpent") || t.contains("fram") || t.contains("wood") || t.contains("floor") ||
                t.contains("cabinet") || t.contains("trim") || t.contains("baseboard") ||
                t.contains("siding") || t.contains("log") || t.contains("fixture") -> "carpenter"
            t.contains("paint") || t.contains("finish") || t.contains("stain") -> "painter"
            t.contains("labor") || t.contains("haul") || t.contains("dump") || t.contains("demo") || t.contains("clean") -> "laborer"
            else -> "carpenter"
        }
    }

    fun tradeRateKey(trade: String): String = "${TakeoffKeys.LABOR_RATE}.${canonicalTradeKey(trade)}"

    fun rateForTrade(trade: String, effects: AnswerEffects = AnswerEffects()): Double {
        val canonical = canonicalTradeKey(trade)
        // 1. Per-trade override wins first (if > 0). No single job-wide rate override:
        //    each trade is always priced by its own trade rate.
        effects.takeoff["${TakeoffKeys.LABOR_RATE}.$canonical"]?.takeIf { it > 0.0 }?.let { return it }
        // 2. Built-in per-trade defaults
        return when (canonical) {
            "mechanic" -> EstimatorDefaults.RATE_MECHANIC
            "electrician" -> EstimatorDefaults.RATE_ELECTRICIAN
            "plumber" -> EstimatorDefaults.RATE_PLUMBER
            "roofer" -> EstimatorDefaults.RATE_ROOFER
            "tile" -> EstimatorDefaults.RATE_TILE
            "hvac" -> EstimatorDefaults.RATE_HVAC
            "drywall" -> EstimatorDefaults.RATE_DRYWALL
            "painter" -> EstimatorDefaults.RATE_PAINTER
            "laborer" -> EstimatorDefaults.RATE_LABORER
            else -> EstimatorDefaults.RATE_CARPENTER
        }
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
