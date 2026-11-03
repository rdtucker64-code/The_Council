package com.dmgallery.campfire.estimator

/**
 * Canonical reference repository for project breakdown and scope structures,
 * extracted directly from proven contractor estimates:
 * - EST-0653 (Pete Plummer - Full Bathroom Remodeling)
 * - EST-42e2 (Shannon Cope - Lean-To Roof Structure & Sheathing)
 * - EST-11d5 (Woodfords Family Services - Carpentry and General Repairs)
 * - EST-881c (Pete Plummer - Shower Unit Removal, Blocking, Installation)
 * - EST-b528 (Woodfords Family Services - Structural Reframe, Roofing & Siding)
 *
 * This reference serves as the single source of truth for how all estimate scopes
 * and project breakdowns must be written across the AI model and deterministic engines.
 */
object ProjectBreakdownReference {

    data class CanonicalEstimateReference(
        val estimateId: String,
        val client: String,
        val title: String,
        val archetype: String,
        val projectBreakdownSummary: String,
        val phases: List<CanonicalPhaseReference>
    )

    data class CanonicalPhaseReference(
        val phaseName: String,
        val category: String,
        val primaryTrade: String,
        val typicalTasks: List<String>
    )

    /**
     * The 5 canonical contractor estimate templates.
     */
    val CANONICAL_REFERENCES = listOf(
        // 1. EST-0653 - Pete Plummer (Comprehensive Bathroom Remodel)
        CanonicalEstimateReference(
            estimateId = "EST-0653",
            client = "Pete Plummer",
            title = "Master Bathroom Remodel & Reconfiguration",
            archetype = "bath_remodel",
            projectBreakdownSummary = "Demolition and Site Protection, Plumbing Installation and Repairs, Structural Preparation and Fixture Installation, Electrical and Ventilation, Drywall and Ceiling Repair, Shower Door Installation, Painting and Finishing",
            phases = listOf(
                CanonicalPhaseReference(
                    phaseName = "Demolition and Site Protection",
                    category = "DEMOLITION & DISPOSAL",
                    primaryTrade = "demo",
                    typicalTasks = listOf(
                        "Protect floors and adjacent rooms with neoprene runners and plastic dust barriers",
                        "Disconnect existing fixtures and cap supply lines",
                        "Tear out existing shower unit, surround, vanity, and damaged drywall to bare studs",
                        "Debris disposal and dump fee haul-away"
                    )
                ),
                CanonicalPhaseReference(
                    phaseName = "Plumbing Installation and Repairs",
                    category = "PLUMBING",
                    primaryTrade = "plumbing",
                    typicalTasks = listOf(
                        "Plumbing rough-in installation and drainage integration",
                        "Relocate shower drain to match new base center/offset",
                        "Install shower valve, riser, and test under full pressure",
                        "Toilet leak investigation and flange repair/reseat"
                    )
                ),
                CanonicalPhaseReference(
                    phaseName = "Structural Preparation and Fixture Installation",
                    category = "BATHROOM REMODELING",
                    primaryTrade = "carpentry",
                    typicalTasks = listOf(
                        "Frame 2x4 and 2x8 solid wood backing between studs for grab bars, doors, and enclosure",
                        "Verify and level subfloor with self-leveling mortar bed under shower base",
                        "Set, level, and anchor multi-piece shower unit or base assembly"
                    )
                ),
                CanonicalPhaseReference(
                    phaseName = "Electrical and Ventilation",
                    category = "ELECTRICAL",
                    primaryTrade = "electrical",
                    typicalTasks = listOf(
                        "Bath ventilation fan installation and ducting to exterior soffit/roof vent",
                        "GFCI outlet circuit integration and vanity lighting hookup"
                    )
                ),
                CanonicalPhaseReference(
                    phaseName = "Drywall and Ceiling Repair",
                    category = "DRYWALL & PAINTING",
                    primaryTrade = "drywall",
                    typicalTasks = listOf(
                        "Install 1/2 in. moisture-resistant drywall and cement backer board around wet perimeter",
                        "Tape all joints with fiberglass mesh tape and apply 3 coats of ready-mix joint compound",
                        "Sand ceiling and walls smooth to Level 4 finish ready for primer"
                    )
                ),
                CanonicalPhaseReference(
                    phaseName = "Shower Door Installation",
                    category = "BATHROOM REMODELING",
                    primaryTrade = "carpentry",
                    typicalTasks = listOf(
                        "Anchor shower door jambs into solid wood backing with silicone waterproofing",
                        "Hang and align glass slider/pivot door panels, sweep seals, and magnetic latch"
                    )
                ),
                CanonicalPhaseReference(
                    phaseName = "Painting and Finishing",
                    category = "CARPENTRY & TRIM",
                    primaryTrade = "paint",
                    typicalTasks = listOf(
                        "Apply 1 coat mildew-resistant water-based interior primer-sealer",
                        "Apply 2 finish coats of premium satin acrylic latex bathroom paint",
                        "Trim touch-ups and miter repair labor around door casing and baseboards",
                        "Apply 100% waterproof silicone sealant along base, vanity, and trim joints"
                    )
                )
            )
        ),

        // 2. EST-42e2 - Shannon Cope (Lean-To Roof Structure & Sheathing)
        CanonicalEstimateReference(
            estimateId = "EST-42e2",
            client = "Shannon Cope",
            title = "Lean-To Roof Structure & Sheathing for Outdoor Storage",
            archetype = "structural_assembly",
            projectBreakdownSummary = "Lean-To Roof Structure and Sheathing: construct 6ft x 10ft lean-to roof attached to barn for ATV storage, install 2x8 ledger board with flashing, triple 2x8 beam on 4x4 pressure-treated posts with concrete deck blocks, 2x8 rafters at 4/12 pitch, and 5/8 in OSB sheathing",
            phases = listOf(
                CanonicalPhaseReference(
                    phaseName = "Lean-To Roof Structure and Sheathing",
                    category = "LEAN-TO ROOF STRUCTURE AND SHEATHING",
                    primaryTrade = "framing",
                    typicalTasks = listOf(
                        "Excavate and level sloped ground at post locations with crushed stone paver gravel",
                        "Place precast concrete deck blocks at consistent level grade elevation",
                        "Erect 4x4 ground-contact pressure-treated timber posts plumb with post caps",
                        "Fasten 2x8 kiln-dried ledger board along existing building framing with structural wood screws and Z-flashing",
                        "Assemble multi-ply 2x8 kiln-dried beam on posts with structural wood connector screws",
                        "Install 2x8 rafters at 16 in. on-center using face-mount hangers at ledger and hurricane ties at beam",
                        "Install 5/8 in. exposure-rated OSB roof sheathing cut to fit with 8D ring-shank nails",
                        "Perform final structural inspection, framing cleanup, and site protection"
                    )
                )
            )
        ),

        // 3. EST-11d5 - Woodfords Family Services (Carpentry and General Repairs)
        CanonicalEstimateReference(
            estimateId = "EST-11d5",
            client = "Woodfords Family Services",
            title = "Facility Carpentry and General Repairs",
            archetype = "general_repairs",
            projectBreakdownSummary = "Carpentry and General Repairs: adjust interior doors, remove/replace closet wire shelving with custom melamine shelves and edge banding, install keyless entry lever lock, caulk bathroom vanities, construct and paint freestanding sliding porch gate",
            phases = listOf(
                CanonicalPhaseReference(
                    phaseName = "Carpentry and General Repairs",
                    category = "CARPENTRY AND GENERAL REPAIRS",
                    primaryTrade = "carpentry",
                    typicalTasks = listOf(
                        "Adjust and plane interior passage doors to close and latch freely",
                        "Remove existing wire shelving and install custom 3/4 in. melamine shelving with matching edge banding",
                        "Install commercial keyless electronic lever entry lockset",
                        "Remove degraded silicone and recaulk bathroom vanity and sink basins",
                        "Fabricate, prime, paint, and install freestanding sliding vinyl porch barrier gate"
                    )
                )
            )
        ),

        // 4. EST-881c - Pete Plummer (Shower Unit Removal, Blocking & Painting)
        CanonicalEstimateReference(
            estimateId = "EST-881c",
            client = "Pete Plummer",
            title = "Targeted Shower Replacement & Drywall Restoration",
            archetype = "shower_replacement",
            projectBreakdownSummary = "Shower Unit Removal, Blocking, and Installation, Painting Patched Drywall Areas, Plumbing relocation/drain adjustment",
            phases = listOf(
                CanonicalPhaseReference(
                    phaseName = "Shower Unit Removal, Blocking, and Installation",
                    category = "SHOWER UNIT REMOVAL & INSTALLATION",
                    primaryTrade = "carpentry",
                    typicalTasks = listOf(
                        "Tear out damaged fiberglass shower enclosure and haul away in contractor bags",
                        "Install solid wood 2x8 blocking across stud bays to support new unit walls",
                        "Level base on mortar bed and secure shower unit with corrosion-resistant screws",
                        "Apply 100% silicone kitchen and bath sealant along all joints and flange edges"
                    )
                ),
                CanonicalPhaseReference(
                    phaseName = "Plumbing Installation and Relocation",
                    category = "PLUMBING",
                    primaryTrade = "plumbing",
                    typicalTasks = listOf(
                        "Reconfigure 2 in. PVC DWV drain piping with flexible Fernco couplings to match shower base",
                        "Connect shower valve and test for water tightness under supply pressure"
                    )
                ),
                CanonicalPhaseReference(
                    phaseName = "Painting Patched Drywall Areas",
                    category = "PAINTING PATCHED DRYWALL AREAS",
                    primaryTrade = "paint",
                    typicalTasks = listOf(
                        "Hang moisture-resistant drywall patches around altered shower perimeter",
                        "Tape seams with self-adhesive mesh tape and apply joint compound coats",
                        "Prime patched walls with water-based interior sealer",
                        "Apply 2 coats of interior satin acrylic latex paint to match room walls"
                    )
                )
            )
        ),

        // 5. EST-b528 - Woodfords Family Services (Major Structural Reframe, Roofing & Siding)
        CanonicalEstimateReference(
            estimateId = "EST-b528",
            client = "Woodfords Family Services",
            title = "Major Structural Reframing, Roofing, Siding & Restoration",
            archetype = "major_reframe",
            projectBreakdownSummary = "Electrical Disconnection and Reconnection, Structural Support, Demolition, and Framing, Roof Demolition, Flashing, and Installation, Exterior Siding and Trim Installation, Interior Finishing and Restoration",
            phases = listOf(
                CanonicalPhaseReference(
                    phaseName = "Electrical Disconnection and Site Prep",
                    category = "PREP",
                    primaryTrade = "electrical",
                    typicalTasks = listOf(
                        "Disconnect and safe-off electrical service and circuits prior to structural work",
                        "Erect heavy-duty exterior shoring and temporary load-bearing weather walls",
                        "Set up staging and scaffolding for upper level exterior work"
                    )
                ),
                CanonicalPhaseReference(
                    phaseName = "Structural Support, Demolition, and Framing",
                    category = "REFRAME / SHEATHING/INSULATION",
                    primaryTrade = "framing",
                    typicalTasks = listOf(
                        "Tear out water-damaged wall framing, windows, and exterior sheathing",
                        "Reframe exterior load-bearing walls with 2x6 studs and 6x6 structural support posts",
                        "Install 7/16 in. Zip System exterior wall sheathing with 2-1/2 in. ring shank nails and taped seams",
                        "Install R21 batt insulation with vapor barrier"
                    )
                ),
                CanonicalPhaseReference(
                    phaseName = "Roof Demolition, Flashing, and Installation",
                    category = "ROOFING/FLASHING",
                    primaryTrade = "roofing",
                    typicalTasks = listOf(
                        "Strip damaged shingles and underlayment down to roof decking",
                        "Install self-adhering ice & water shield membrane at eaves and sidewall transitions",
                        "Install aluminum drip edge and galvanized metal step/counter flashing",
                        "Install architectural fiberglass asphalt shingles with coil roofing nails"
                    )
                ),
                CanonicalPhaseReference(
                    phaseName = "Exterior Siding and Trim Installation",
                    category = "SIDING/TRIM",
                    primaryTrade = "siding",
                    typicalTasks = listOf(
                        "Install 1/4 log siding or lap siding matched to existing building exterior",
                        "Install rough-sawn exterior 2x4 trim boards around window and corner openings",
                        "Apply exterior acrylic latex stain/paint matched to existing finish",
                        "Apply commercial polyurethane exterior caulking at all siding-to-trim junctions"
                    )
                ),
                CanonicalPhaseReference(
                    phaseName = "Interior Finishing and Restoration",
                    category = "INTERIOR FINISHING",
                    primaryTrade = "carpentry",
                    typicalTasks = listOf(
                        "Hang and tape interior drywall panels over insulated wall sections",
                        "Install new interior window trim, stool, and apron",
                        "Paint restored interior surfaces with primer and 2 finish coats",
                        "Reconnect electrical circuits, devices, and conduct final punch-list walkthrough"
                    )
                )
            )
        )
    )

    /**
     * Builds reference guidance for the AI model's system prompt so that every generated scope
     * follows the proven phase naming, chronological workflow order, and actionable bullet structure.
     */
    fun getPromptReferenceGuidance(): String = buildString {
        appendLine("CANONICAL SCOPE OF WORK & PROJECT BREAKDOWN STANDARDS:")
        appendLine("Every estimate scope you create must match the professional caliber, phase naming, and structure of these 5 approved contractor reference estimates:")
        appendLine()
        CANONICAL_REFERENCES.forEach { ref ->
            appendLine("• ARCHETYPE: ${ref.title} (${ref.client})")
            appendLine("  Summary Breakdown: \"${ref.projectBreakdownSummary}\"")
            appendLine("  Phases:")
            ref.phases.forEach { p ->
                appendLine("    - ${p.phaseName} [Category: ${p.category}] [Trade: ${p.primaryTrade}]")
                p.typicalTasks.take(2).forEach { t ->
                    appendLine("        • $t")
                }
            }
            appendLine()
        }
        appendLine("RULES FOR YOUR SCOPE GENERATION:")
        appendLine("1. Phase Titles: Use clear, descriptive phase headers (e.g. \"Demolition and Site Protection\", \"Plumbing Installation and Repairs\", \"Structural Support and Framing\", \"Drywall and Ceiling Repair\", \"Painting and Finishing\").")
        appendLine("2. Task Descriptions: Start every task with an active verb (Install, Protect, Disconnect, Frame, Level, Fasten, Hang, Tape, Apply).")
        appendLine("3. Scope Completeness: Do not leave out preparatory steps (floor protection, dust barrier, dumpster/dump fee) or finish steps (sealing, priming, punch-list cleanup).")
        appendLine("4. No Pricing: Only output chronological phases and actionable work tasks. Costs are calculated afterward from approved tasks.")
    }

    /**
     * Finds the closest matching canonical template for a given project description or archetype.
     */
    fun findTemplateForBrief(brief: String): CanonicalEstimateReference {
        val b = brief.lowercase()
        return when {
            b.contains("lean-to") || b.contains("lean to") || b.contains("shed") || b.contains("carport") ->
                CANONICAL_REFERENCES[1] // Shannon Cope
            b.contains("reframe") || b.contains("rot") || b.contains("structural") && b.contains("roof") ->
                CANONICAL_REFERENCES[4] // Woodfords major reframe
            b.contains("repair") || b.contains("handyman") || b.contains("door") && b.contains("shelv") ->
                CANONICAL_REFERENCES[2] // Woodfords general repairs
            b.contains("shower") && (b.contains("stall") || b.contains("unit") || b.contains("insert")) ->
                CANONICAL_REFERENCES[3] // Pete Plummer shower replacement
            else ->
                CANONICAL_REFERENCES[0] // Pete Plummer full bathroom remodel
        }
    }
}
