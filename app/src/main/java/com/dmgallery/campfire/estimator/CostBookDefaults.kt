package com.dmgallery.campfire.estimator

/**
 * Preloaded catalog of actual material unit costs, hardware prices, and dumpster fees
 * derived from verified real-world contractor estimates.
 */
object CostBookDefaults {

    /**
     * Keys whose default seed prices are unverified public-retail placeholders (Round Five / Seven).
     * PhaseBreakdownEngine keeps these visibly marked priceUnverified = true until Ryan scans a receipt
     * (which raises sampleCount > 1 or updates the entry).
     */
    val UNVERIFIED_PLACEHOLDER_KEYS: Set<String> = setOf(
        "drywall.compound.quart",
        "drywall.compound.gallon",
        "fasteners.deck.stainless_350ct",
        "fasteners.deck.coated_5lb",
        "fasteners.deck.hidden_clip_box",
        "lumber.stair_stringer.2x12x12_pt",
        "lumber.stair_stringer.2x12x8_pt",
        "lumber.stair_tread.5_4x6x8_pt",
        "lumber.framing.2x8x12_pt",
        "lumber.stud.2x6x9_precut",
        "lumber.stud.2x6x8_precut",
        "lumber.plate.2x6x12_kd",
        "sheathing.osb.7_16_wall"
    )

    private fun entry(
        key: String,
        name: String,
        unit: String,
        trade: String,
        cost: Double
    ): CostBookEntity = CostBookEntity(
        key = key,
        canonicalName = name,
        unit = unit,
        trade = trade,
        lastUnitCost = cost,
        medianUnitCost = cost,
        minUnitCost = cost,
        maxUnitCost = cost,
        sampleCount = 1,
        updatedAt = System.currentTimeMillis()
    )

    val ENTRIES: List<CostBookEntity> = listOf(
        // ── Carpentry, Lumber & Framing ──
        entry("lumber.stud.2x4x8", "2 in. x 4 in. x 8 ft. Prime Wood Stud", "ea", "framing", 7.31),
        entry("lumber.board.1x2x8", "1 in. x 2 in. x 8 ft. Primed Finger-Joint Wood Board", "ea", "finish_carpentry", 7.81),
        entry("lumber.stud.2x8x8_kd", "2 in. x 8 in. x 8 ft. Kiln-Dried Whitewood Stud", "ea", "framing", 26.20),
        entry("lumber.rafter.2x8x8", "2 in. x 8 in. x 8 ft. Kiln-Dried Framing Lumber Rafters", "ea", "framing", 9.32),
        entry("lumber.ledger.2x8x10", "2 in. x 8 in. x 10 ft. Kiln-Dried Framing Lumber Ledger", "ea", "framing", 26.27),
        entry("lumber.beam.2x8x10", "2 in. x 8 in. x 10 ft. Kiln-Dried Framing Lumber for Beam", "ea", "framing", 18.24),
        entry("lumber.stud.2x6x10", "2x6x10 Framing Lumber", "ea", "framing", 18.00),
        entry("lumber.stud.2x8x8_rough", "2x8x8 KD", "ea", "framing", 20.00),
        entry("lumber.post.4x4x8_pt", "4 in. x 4 in. x 8 ft. Ground Contact Pressure-Treated Timber Post", "ea", "foundation", 31.09),
        entry("lumber.post.4x4x8", "4x4x8", "ea", "framing", 12.00),
        entry("lumber.post.6x6x12", "6x6x12", "ea", "framing", 52.00),
        entry("lumber.trim.2x4_rough", "Rough Sawn 2x4 Trim", "ea", "siding", 8.00),
        entry("lumber.panel.melamine_4x8", "3/4 in. x 4 ft. x 8 ft. White Melamine Panel", "sheet", "finish_carpentry", 53.42),
        entry("lumber.edge_banding.melamine", "3/4 in. x 25 ft. White Melamine Edge Banding", "roll", "finish_carpentry", 18.42),
        entry("railing.vinyl.36x6", "36 in. x 6 ft. White Vinyl Railing Section", "ea", "finish_carpentry", 93.42),

        // ── Foundation, Ground & Deck Blocks ──
        entry("foundation.deck_block.10x10", "Concrete Deck Block 10 in. x 10 in. x 8 in.", "ea", "foundation", 18.34),
        entry("foundation.gravel.paver_base", "Crushed Stone / Paver Base Gravel", "bag", "foundation", 14.26),
        entry("hardware.post_cap.4x4", "Galvanized Steel 4x4 Post Cap Bracket", "ea", "foundation", 19.51),

        // ── Structural Framing Hardware & Fasteners ──
        entry("hardware.rafter_hanger.2x8", "2x8 Face-Mount Galvanized Rafter Hangers", "ea", "framing", 5.25),
        entry("hardware.hurricane_tie", "Galvanized Rafter / Hurricane Ties", "ea", "framing", 3.85),
        entry("flashing.z_flashing.10ft", "10 ft. Galvanized Metal Z-Flashing", "ea", "roofing", 32.02),
        entry("screws.connector.1_5in", "1-1/2 in. Structural Wood Connector Screws", "pack", "framing", 36.02),
        entry("screws.structural.5x5_16", "5/16 in. x 5 in. Exterior Structural Wood Screws", "pack", "framing", 46.02),
        entry("screws.framing.3_5in", "3-1/2 in. Exterior Structural Framing Screws", "box", "framing", 56.02),
        entry("screws.structural.10in", "10 Inch Structural Screws", "box", "framing", 65.00),
        entry("screws.construction.3in", "3 in. Wood Construction Screws", "box", "framing", 24.18),
        entry("screws.multi_purpose", "Multi-Purpose Construction Screws Box", "box", "carpentry", 23.42),
        entry("nails.framing.8d_ring", "2-3/8 in. 8D Ring-Shank Framing / Sheathing Nails", "box", "framing", 37.52),
        entry("nails.framing.3_5in", "3 1/2\" Framing Nails", "box", "framing", 120.00),
        entry("nails.sheathing.2_5in", "2 1/2\" Ring Shank Sheathing Nails", "box", "framing", 120.00),
        // UNVERIFIED PLACEHOLDER prices (Round Seven / Eight) — visibly unverified until Ryan replaces from receipts.
        entry("fasteners.deck.stainless_350ct", "316 Stainless Steel Deck Screws (350-ct box)", "box", "framing", 115.00),
        entry("fasteners.deck.coated_5lb", "Exterior Coated Deck Screws (5 lb box)", "box", "framing", 34.00),
        entry("fasteners.deck.hidden_clip_box", "Hidden Deck Fastener Clips & Screws (90-ct box)", "box", "framing", 49.00),
        entry("lumber.stair_stringer.2x12x12_pt", "2x12x12 Pressure-Treated Stair Stringer Lumber", "ea", "framing", 34.00),
        entry("lumber.stair_stringer.2x12x8_pt", "2x12x8 Pressure-Treated Stair Stringer Lumber", "ea", "framing", 24.50),
        entry("lumber.stair_tread.5_4x6x8_pt", "5/4x6x8 Pressure-Treated Stair Tread Boards", "ea", "framing", 14.50),
        entry("lumber.framing.2x8x12_pt", "2x8x12 Pressure-Treated Framing / Rim Lumber", "ea", "framing", 22.50),
        entry("lumber.stud.2x6x9_precut", "2x6 x 104-5/8 in. (9 ft) KD Framing Stud", "ea", "framing", 9.50),
        entry("lumber.stud.2x6x8_precut", "2x6 x 92-5/8 in. (8 ft) KD Framing Stud", "ea", "framing", 8.25),
        entry("lumber.plate.2x6x12_kd", "2x6x12 KD Plate Lumber", "ea", "framing", 12.50),
        entry("sheathing.osb.7_16_wall", "7/16 in. x 4 ft. x 8 ft. OSB Wall Sheathing", "sheet", "framing", 16.50),
        entry("hardware.structural_lot", "Structural Hardware", "lot", "framing", 75.00),

        // ── Roof Sheathing, Siding & Insulation ──
        entry("sheathing.osb.5_8", "5/8 in. x 4 ft. x 8 ft. Rated OSB Roof Sheathing", "sheet", "framing", 30.51),
        entry("sheathing.zip.7_16", "7/16 Zip System", "sheet", "framing", 45.00),
        entry("siding.log.quarter", "1/4 Log Siding", "sqft", "siding", 5.50),
        entry("nails.siding_trim", "Nails", "box", "siding", 35.00),
        entry("insulation.batt.r21", "R21 Batt Insulation", "bag", "insulation", 120.00),

        // ── Roofing & Flashing ──
        entry("roofing.shingles.architectural", "Architectural Shingles", "lot", "roofing", 249.00),
        entry("roofing.underlayment.ice_water", "Ice & Water Shield", "roll", "roofing", 30.00),
        entry("roofing.underlayment.synthetic", "Roofing Underlayment", "roll", "roofing", 60.00),
        entry("roofing.drip_edge", "Drip Edge", "ea", "roofing", 46.00),
        entry("roofing.flashing", "Flashing", "ea", "roofing", 16.00),

        // ── Drywall, Backer Board & Patching ──
        entry("drywall.panel.backer_board_1_2", "1/2 in cement backer board sheets", "sheet", "drywall", 16.75),
        entry("drywall.panel.mr_backer_1_2", "1/2 in. x 4 ft. x 8 ft. Moisture-Resistant Drywall / Cement Backer Board", "sheet", "drywall", 18.50),
        entry("drywall.panel.mr_1_2", "1/2 in. x 4 ft. x 8 ft. Moisture-Resistant Drywall Panel", "sheet", "drywall", 18.50),
        entry("drywall.panel.standard_1_2", "1/2\" Drywall", "sheet", "drywall", 15.50),
        entry("drywall.tape.mesh", "Self-Adhesive Fiberglass Mesh Drywall Joint Tape", "roll", "drywall", 18.95),
        entry("drywall.tape.paper", "Paper Joint Tape (250 ft roll)", "roll", "drywall", 4.95),
        entry("drywall.compound.tub", "Ready-to-Use All-Purpose Joint Compound", "tub", "drywall", 25.18),
        entry("drywall.compound.bucket", "All-purpose joint compound (4.5 gal pre-mixed bucket)", "ea", "drywall", 19.50),
        // UNVERIFIED PLACEHOLDER prices (Round Five) — Ryan corrects these from receipts via the cost book.
        entry("drywall.compound.quart", "All-purpose joint compound — 1 qt tub", "ea", "drywall", 9.00),
        entry("drywall.compound.gallon", "All-purpose joint compound — 1 gal tub", "ea", "drywall", 14.00),
        entry("drywall.sponges.dual_grit", "Drywall dual-grit sanding sponges (medium / fine)", "ea", "drywall", 3.50),
        entry("drywall.screws.1_1_4", "1-1/4 in. coarse-thread drywall screws", "lbs", "drywall", 4.25),
        entry("drywall.screws.1_5_8", "1-5/8 in. Drywall Screws", "box", "drywall", 18.50),
        entry("drywall.screws.box", "Drywall screws", "box", "drywall", 18.50),

        // ── Flooring, LVP & Transitions ──
        entry("flooring.lvp.carton", "Luxury Vinyl Plank (LVP) Flooring Cartons", "carton", "flooring", 52.00),
        entry("flooring.underlayment.vapor_barrier", "Acoustic vapor barrier flooring underlayment (100 sq ft roll)", "roll", "flooring", 35.00),
        entry("flooring.transition.multi_purpose", "Matching 4-in-1 multi-purpose transition molding / threshold (72 in.)", "ea", "flooring", 28.50),
        entry("flooring.install_kit.spacers", "Flooring installation spacer kit & tapping block", "lot", "flooring", 14.50),

        // ── Paint, Primer & Sundries ──
        entry("paint.satin.interior_1gal", "1 Gal. Interior Satin Acrylic Latex Paint", "gal", "paint", 44.18),
        entry("paint.primer.water_based_1gal", "1 Gal. Interior Water-Based Primer-Sealer", "gal", "paint", 30.18),
        entry("paint.semi_gloss.exterior_1qt", "1 Quart White Exterior Semi-Gloss Paint", "quart", "paint", 26.50),
        entry("paint.match.1gal", "Paint Match", "gal", "paint", 48.00),
        entry("paint.stain.exterior_1gal", "Exterior Stain Match", "gal", "siding", 55.00),
        entry("paint.tape.painters_1_88", "1.88 in. blue multi-surface painter's masking tape (60 yd roll)", "roll", "paint", 7.95),
        entry("paint.roller_covers.microfiber", "9 in. x 3/8 in. microfiber paint roller cover sleeves (3-pack)", "pack", "paint", 11.50),
        entry("paint.brush.sash_2_5in", "2.5 in. angled sash synthetic trim paintbrush", "ea", "paint", 12.00),
        entry("paint.drop_cloth.plastic", "Heavyweight 9 ft x 12 ft plastic drop cloths & surface protection", "lot", "paint", 9.50),
        entry("caulk.silicone.bath_10oz", "10.1 oz. 100% Silicone Kitchen and Bath Sealant", "tube", "fixtures", 14.21),
        entry("caulk.silicone.clear_10oz", "10.1 oz. Clear Silicone Caulk", "tube", "carpentry", 9.50),
        entry("caulk.exterior.sealant", "Exterior Caulking & Sealants", "lot", "siding", 18.00),

        // ── Finish Trim & Millwork ──
        entry("trim.baseboard.mdf_primed", "Primed MDF Baseboard Trim Molding", "lf", "finish_carpentry", 2.25),
        entry("trim.baseboard", "Baseboard", "lf", "finish_carpentry", 2.25),
        entry("trim.window", "Window Trim", "lf", "finish_carpentry", 2.75),

        // ── Plumbing & DWV ──
        entry("plumb.dwv.pvc_assortment_2in", "2 in. PVC DWV Drain Pipe and Fittings Assortment", "lot", "plumbing", 49.20),
        entry("plumb.p_trap.pvc_2in", "2 in. PVC P-trap with cleanout union", "ea", "plumbing", 7.25),
        entry("plumb.fittings.pvc_pack", "2 in. PVC DWV fittings pack (elbows, 45s, sanitary tee, couplings)", "lot", "plumbing", 18.50),
        entry("plumb.cement.primer_pack", "PVC purple primer and medium solvent cement combo pack (8 oz)", "ea", "plumbing", 14.25),
        entry("plumb.suspension.j_hooks", "Pipe suspension J-hooks and galvanized hanger straps", "lot", "plumbing", 8.50),
        entry("plumb.coupling.fernco_2in", "2 in. Flexible Coupling (Fernco)", "ea", "plumbing", 16.60),
        entry("plumb.valves.shutoff_1_2", "1/2 in. brass quarter-turn ball shutoff valves", "ea", "plumbing", 11.50),
        entry("plumb.pex.fittings_pack", "1/2 in. PEX crimp rings & brass elbow fittings pack", "lot", "plumbing", 16.00),
        entry("plumb.teflon.tape", "PTFE thread seal tape (Teflon tape)", "ea", "plumbing", 2.50),

        // ── Electrical ──
        entry("elect.faceplate.duplex", "Duplex / decorator unbreakable wall faceplates (white)", "ea", "electrical", 1.25),
        entry("elect.box.single_gang", "Single-gang electrical box (18 cu. in. new/old work)", "ea", "electrical", 1.85),
        entry("elect.wire_nuts.pack", "Assorted wire nuts & grounding pig-tail screws pack", "lot", "electrical", 6.50),
        entry("elect.faceplate.switch", "Single-pole toggle / rocker switch wall faceplates (white)", "ea", "electrical", 1.25),

        // ── Additional Hardware & Fasteners ──
        entry("framing.nails.16d_sinker", "3-1/2 in. 16d framing nails", "lbs", "framing", 3.25),
        entry("framing.anchors.wedge", "1/2 in. x 7 in. wedge anchor bolts / Tapcon concrete screws", "ea", "framing", 2.15),
        entry("framing.joist_hangers.2x8", "Simpson Strong-Tie joist hangers (2x8 / 2x10 galvanized)", "ea", "framing", 2.45),
        entry("framing.nails.joist_hanger", "10d 1-1/2 in. structural connector joist hanger nails", "lbs", "framing", 4.50),
        entry("framing.hurricane_ties.h2_5a", "Simpson Strong-Tie hurricane ties (H2.5A galvanized)", "ea", "framing", 1.65),
        entry("framing.nails.connector_8d", "8d 1-1/2 in. structural connector nails", "lbs", "framing", 4.50),
        entry("framing.nails.sheathing_8d", "8d ring-shank common sheathing nails", "lbs", "framing", 3.25),
        entry("framing.adhesive.subfloor", "Heavy-duty subfloor and construction adhesive (28 oz tube)", "ea", "framing", 9.85),

        // ── Demolition, Disposal & Site Protection ──
        entry("demo.trash_bags.contractor_42gal", "Heavy-Duty 42-Gal. Contractor Trash Bags", "pack", "demo", 33.17),
        entry("demo.dump_fee.standard", "Dump Fee", "lot", "demo", 150.00),
        entry("demo.dump_fee.large", "Debris disposal and dump fee", "lot", "demo", 150.00),
        entry("prep.ram_board.100ft", "Floor protection runner / Ram Board (100 ft roll)", "roll", "site_prep", 38.00),
        entry("prep.dust_barrier.zipper_kit", "Poly dust barrier plastic & zipper kit", "lot", "site_prep", 28.50),
        entry("prep.temp_walls.sqft", "Temp Walls / Weatherproofing", "sqft", "site_prep", 12.00),
        entry("prep.shoring.exterior", "Exterior Shoring", "lot", "site_prep", 250.00),
        entry("equipment.staging", "Staging", "ea", "prep", 350.00)
    )

    suspend fun seedIfEmpty(costBookDao: CostBookDao) {
        if (costBookDao.count() == 0) {
            costBookDao.upsertAll(ENTRIES)
        }
    }

    suspend fun resetToDefaults(
        costBookDao: CostBookDao,
        priceObservationDao: PriceObservationDao? = null
    ) {
        costBookDao.deleteAll()
        try {
            priceObservationDao?.deleteAll()
        } catch (_: Exception) {}
        costBookDao.upsertAll(ENTRIES)
    }
}
