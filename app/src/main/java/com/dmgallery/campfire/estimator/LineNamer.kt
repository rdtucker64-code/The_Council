package com.dmgallery.campfire.estimator

/**
 * Normalizes line item names for the Cost Estimator:
 *  - Strips all parentheses and brackets so line items display cleanly
 *    (e.g., "Labor", "2x8 8ft Lumber", "5/8th Sheathing Sheet").
 *  - Standardizes lumber keys and canonical display names to support accurate
 *    same-size/length material consolidation.
 */
object LineNamer {

    data class LumberKey(
        val nominal: String, // e.g. "2x8", "2x4", "2x6", "4x4"
        val lengthFt: Int?   // e.g. 8, 10, 12, 16
    ) {
        val canonicalName: String
            get() = if (lengthFt != null) "$nominal ${lengthFt}ft Lumber" else "$nominal Lumber"

        val mergeKey: String
            get() = "lumber_${nominal}_${lengthFt ?: "var"}"
    }

    private val CUSTOMER_SUPPLIED_REGEX = Regex(
        """\b(?:customer|client|homeowner|owner)[\s-]+(?:supplied|provided|furnished)\b|\bsupplied\s+by\s+(?:the\s+)?(?:customer|client|homeowner|owner)\b|\b(?:customer|client|homeowner|owner)\s+(?:provides?|supplies?|already\s+has|owns?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val CUSTOMER_WORDING_REGEX = Regex(
        """\b(?:customer|homeowner|owner)[\s-]+(?:supplied|provided|furnished)\b|\bsupplied\s+by\s+(?:the\s+)?(?:customer|homeowner|owner)\b|\b(?:customer|homeowner|owner)\s+(?:provides?|supplies?|already\s+has|owns?)\b""",
        RegexOption.IGNORE_CASE
    )

    fun isCustomerSupplied(text: String): Boolean = CUSTOMER_SUPPLIED_REGEX.containsMatchIn(text)

    fun customerSuppliedMatch(text: String): MatchResult? = CUSTOMER_SUPPLIED_REGEX.find(text)

    fun prefersCustomerSuppliedLabel(text: String): Boolean = CUSTOMER_WORDING_REGEX.containsMatchIn(text)

    /**
     * Cleans a line item description by removing any parentheses/brackets,
     * stripping awkward technical tags, and normalizing whitespace.
     */
    fun clean(raw: String): String {
        if (raw.isBlank()) return ""

        var s = raw.trim()

        // 1. Labor line is always simply "Labor"
        val lower = s.lowercase()
        if (lower == "labor" || lower.startsWith("labor:") || lower.startsWith("labor -") || lower.startsWith("labor /")) {
            return "Labor"
        }

        // 2. Remove client/customer-supplied tags and track status
        val isSupplied = isCustomerSupplied(lower)
        val useCustomerLabel = prefersCustomerSuppliedLabel(lower)

        // 3. Strip redundant parenthetical annotations
        s = s.replace(Regex("""\(\s*1\s*bag\s*per\s*deck\s*block\s*\)""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""\(\s*(?:client|customer|homeowner|owner)[\s-]+(?:supplied|provided|furnished)\s*\)""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""\(\s*supplied\s+by\s+(?:the\s+)?(?:client|customer|homeowner|owner)\s*\)""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""\(\s*\d+(?:\.\d+)?\s*(?:hrs?|hours?)[^)]*\)""", RegexOption.IGNORE_CASE), "")

        // 4. For all remaining parentheses or brackets, remove the delimiter characters
        s = s.replace("(", " ").replace(")", " ").replace("[", " ").replace("]", " ")

        // 5. Remove internal repeated phrases or boilerplate tags
        s = s.replace(Regex("""\b(?:client|customer|homeowner|owner)[\s-]+(?:supplied|provided|furnished)\b""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""\bsupplied\s+by\s+(?:the\s+)?(?:client|customer|homeowner|owner)\b""", RegexOption.IGNORE_CASE), "")

        // 6. Collapse whitespace and trim leading/trailing punctuation
        s = s.replace(Regex("""\s+"""), " ").trim()
        s = s.trim(',', '-', ':', ';', '/', '\\', '.')

        // If it was customer/client supplied, append a clean suffix
        val suppliedSuffix = if (useCustomerLabel) "Customer supplied" else "Client Supplied"
        if (isSupplied && !s.contains("Client Supplied", ignoreCase = true) && !s.contains("Customer supplied", ignoreCase = true)) {
            s = if (s.isBlank()) "$suppliedSuffix Material" else "$s - $suppliedSuffix"
        }

        // Special case: canonicalize standard framing lumber rafters/beams/ledgers
        val lk = parseLumberKey(s)
        if (lk != null && (s.contains("framing lumber", ignoreCase = true) ||
                    s.contains("kiln-dried", ignoreCase = true) ||
                    s.endsWith("rafters", ignoreCase = true) ||
                    s.endsWith("beam", ignoreCase = true) ||
                    s.endsWith("ledger", ignoreCase = true))
        ) {
            return if (isSupplied) "${lk.canonicalName} - $suppliedSuffix" else lk.canonicalName
        }

        return s.ifBlank { "Materials & Supplies" }
    }

    /**
     * Parses nominal lumber dimensions (e.g. 2x8, 2x4, 2x6, 4x4) and stock length (e.g. 8ft, 10ft).
     * Excludes sheet goods, panels, drywall, backer board, and fractional dimensions (1/2, 5/8, etc.).
     */
    fun parseLumberKey(desc: String): LumberKey? {
        val lower = desc.lowercase()

        // Sheet goods, panels, drywall, cement board, underlayment, sheathing, hardware (hangers),
        // and specialty deck posts/rims/stringers or named wall studs/plates are NOT generic dimension lumber.
        if (lower.contains("sheet") || lower.contains("drywall") || lower.contains("backer") ||
            lower.contains("greenboard") || lower.contains("cement") || lower.contains("plywood") ||
            lower.contains("osb") || lower.contains("panel") || lower.contains("underlayment") ||
            lower.contains("sheath") || lower.contains("sheathing") || lower.contains("hanger") ||
            lower.contains("timber post") || lower.contains("support post") || lower.contains("ground contact") ||
            lower.contains("stringer") || lower.contains("tread") ||
            lower.contains("precut") || lower.contains("104-5/8") || lower.contains("92-5/8") ||
            lower.contains("bottom plate") || lower.contains("top plate") || lower.contains("sill plate") ||
            Regex("""\brim\b""").containsMatchIn(lower)
        ) {
            return null
        }

        // Must not be fractional thickness (e.g. 1/2 in., 5/8 in., 3/4 in.)
        if (Regex("""\d/\d""").containsMatchIn(lower)) {
            return null
        }

        // Must be lumber/timber/framing/beam/rafter/ledger/stud/joist or contain explicit lumber keywords
        val isLumber = lower.contains("lumber") || lower.contains("beam") || lower.contains("rafter") ||
            lower.contains("ledger") || lower.contains("stud") || lower.contains("joist") ||
            lower.contains("post") || lower.contains("timber") || lower.contains("framing")

        if (!isLumber) {
            return null
        }

        val nominalRegex = Regex("""(?<!/)\b([1246])\s*(?:in\.?|\")?\s*[xX×]\s*([2468]|10|12)\b""")
        val match = nominalRegex.find(lower) ?: return null
        val dim1 = match.groupValues[1]
        val dim2 = match.groupValues[2]

        // Only standard dimension lumber
        val nominal = "${dim1}x${dim2}"
        if (nominal !in setOf("2x4", "2x6", "2x8", "2x10", "2x12", "4x4", "4x6", "6x6", "1x4", "1x6", "1x8")) {
            return null
        }

        // Length in feet: e.g. 8 ft, 8ft, 10 ft, 10', 12ft
        val lenRegex = Regex("""\b(\d+)\s*(?:ft\.?|feet|foot|')\b""")
        val lenMatch = lenRegex.find(lower)
        val lengthFt = lenMatch?.groupValues?.get(1)?.toIntOrNull()

        return LumberKey(nominal, lengthFt)
    }

    /**
     * Maps common consumables/incidentals to a single canonical deduplication key so
     * different phrasings across adders ("Heavyweight 9 ft x 12 ft plastic drop cloths",
     * "Heavy-Duty Canvas Drop Cloth", "Plastic drop cloths & surface protection") collapse
     * into one line instead of duplicating.
     */
    fun canonicalIncidentalKey(description: String): String? {
        val d = description.lowercase()
        return when {
            d.contains("drop cloth") || (d.contains("tarp") && !d.contains("cargo")) -> "incidental_drop_cloth"
            d.contains("trash bag") || d.contains("contractor bag") -> "incidental_trash_bags"
            d.contains("painter's tape") || d.contains("painters tape") || d.contains("masking tape") || d.contains("blue tape") -> "incidental_painters_tape"
            d.contains("joint compound") || d.contains("drywall mud") -> "incidental_joint_compound"
            d.contains("joint tape") || d.contains("mesh tape") || d.contains("drywall tape") -> "incidental_joint_tape"
            d.contains("sanding block") || d.contains("sanding sponge") || d.contains("sandpaper") -> "incidental_sanding"
            d.contains("brad nail") || d.contains("finish nail") -> "incidental_brad_nails"
            d.contains("16d") || d.contains("framing nail") || d.contains("sinker nail") -> "incidental_framing_nails"
            d.contains("8d") || d.contains("sheathing nail") -> "incidental_sheathing_nails"
            d.contains("hanger nail") || d.contains("strong-drive") || d.contains("connector screw") -> "incidental_hanger_nails"
            d.contains("joist hanger") -> "incidental_joist_hangers"
            d.contains("hurricane tie") || d.contains("rafter tie") -> "incidental_hurricane_ties"
            d.contains("drywall screw") || d.contains("coarse-thread") || d.contains("sheetrock screw") -> "incidental_drywall_screws"
            d.contains("corner bead") -> "incidental_corner_bead"
            d.contains("painter's caulk") || d.contains("painters caulk") || (d.contains("acrylic latex") && d.contains("caulk")) -> "incidental_painters_caulk"
            d.contains("silicone") && (d.contains("caulk") || d.contains("sealant")) -> "incidental_silicone_caulk"
            d.contains("roller cover") || d.contains("roller frame") || d.contains("paint tray") -> "incidental_paint_rollers"
            d.contains("paint brush") || d.contains("angled sash") -> "incidental_paint_brushes"
            d.contains("primer") && (d.contains("drywall") || d.contains("pva") || d.contains("stain") || d.contains("paint")) -> "incidental_primer"
            d.contains("pvc primer") || d.contains("pvc cement") || d.contains("solvent cement") -> "incidental_pvc_cement"
            d.contains("teflon") || d.contains("ptfe") || d.contains("pipe dope") || d.contains("thread seal") -> "incidental_thread_seal"
            d.contains("plumber's putty") || d.contains("plumbers putty") -> "incidental_plumbers_putty"
            d.contains("construction adhesive") || d.contains("subfloor adhesive") || d.contains("liquid nails") -> "incidental_construction_adhesive"
            d.contains("wire nut") || d.contains("wire connector") -> "incidental_wire_nuts"
            d.contains("romex staple") || d.contains("cable staple") -> "incidental_cable_staples"
            else -> null
        }
    }
}


/**
 * BRIEF-LEVEL SUPPLY STATUS (Round Five, Fix 1)
 * Who supplies which PRIMARY material is decided from the brief, clarifier notes and answer flags,
 * never from whether each scope task happens to repeat "customer-supplied".
 *
 * Parsing is clause-by-clause so "customer-supplied shower stall. Paint affected walls." only marks
 * FIXTURE, and a clause where the contractor supplies something never zeroes it. Fasteners, sealant,
 * hardware, tape, compound etc. are never primaries and are always charged.
 */
class SupplyContext private constructor(private val supplied: Set<Category>) {

    enum class Category { FIXTURE, APPLIANCE, FLOORING, DECKING_RAILING, PAINT, DRYWALL, FRAMING }

    fun supplies(category: Category): Boolean = category in supplied

    /** True when [description] is a primary of a category the customer supplies. */
    fun suppliesLine(description: String): Boolean {
        val c = categoryOfText(description) ?: return false
        return c in supplied
    }

    companion object {
        val NONE = SupplyContext(emptySet())

        private val NON_PRIMARY = Regex(
            """\b(?:fasten\w*|nails?|screws?|lags?|bolts?|anchors?|hangers?|brackets?|post\s+(?:base|cap)s?|deck\s+blocks?|footings?|""" +
                """concrete|stringers?|rim\b|blocking|adhesive|caulk\w*|silicone|sealant|seal|tape|hardware|hinges?|handles?|pulls?|knobs?|""" +
                """curtains?|rods?|valves?|drain\w*|traps?|fittings?|underlayment|transitions?|thresholds?|sponges?|brush(?:es)?|rollers?|""" +
                """compound|mud|trim\s*kit|faceplate|head|labor|labour)\b""",
            RegexOption.IGNORE_CASE
        )
        private val FIXTURE = Regex("""\b(?:shower|bath\s?tub|tub|vanity|toilet|sink|faucet|stall|enclosure|surround)\b|\bpan\b""", RegexOption.IGNORE_CASE)
        private val APPLIANCE = Regex("""\b(?:appliances?|refrigerator|fridge|dishwasher|range|oven|washer|dryer|microwave|water\s+heater)\b""", RegexOption.IGNORE_CASE)
        private val FLOORING = Regex("""\b(?:flooring|lvp|vinyl\s+plank|laminate|hardwood|carpet)\b""", RegexOption.IGNORE_CASE)
        private val DECKING_RAILING = Regex(
            """\b(?:decking|deck\s+boards?|cedar\s+(?:deck\w*|railing\w*|rail\w*|baluster\w*|spindle\w*|post\w*)|trex|composite\s+deck\w*|""" +
                """railing\w*|handrail\w*|top\s+rail\w*|bottom\s+rail\w*|railing\s+posts?|balusters?|spindles?|pickets?)\b""",
            RegexOption.IGNORE_CASE
        )
        private val STRUCTURAL_SUPPORT_POST = Regex(
            """\b(?:4x4|6x6|pressure[\s-]?treated|ground[\s-]?contact|support\s+post|timber\s+post|deck\s+post)\b""",
            RegexOption.IGNORE_CASE
        )
        private val PAINT = Regex("""\b(?:paint|primer|latex)\b""", RegexOption.IGNORE_CASE)
        private val DRYWALL = Regex("""\b(?:drywall|sheetrock|backer\s*board|cement\s+board|greenboard)\b""", RegexOption.IGNORE_CASE)
        private val FRAMING = Regex("""\b(?:studs?|joists?|rafters?|lumber|beams?|ledger)\b|\b[1246]x\d+\b""", RegexOption.IGNORE_CASE)

        private val CONTRACTOR = Regex(
            """\b(?:contractor|i|we)\b[^,.;]{0,15}\b(?:supplies|supply|supplying|provides?|providing|furnish(?:es)?|buys?)\b|""" +
                """\bsupplied\s+by\s+(?:the\s+)?contractor\b""",
            RegexOption.IGNORE_CASE
        )
        private val CLAUSE_SPLIT = Regex("""[.;!?\n,]+""")
        private val BOUNDARY = Regex(
            """\b(?:and|then|but)\s+(?:also\s+)?(?:patch|paint|install|remove|replace|hang|frame|repair|reuse|move|demo\w*|protect)\b""",
            RegexOption.IGNORE_CASE
        )

        private fun categoriesIn(text: String): Set<Category> {
            val out = mutableSetOf<Category>()
            if (FIXTURE.containsMatchIn(text)) out += Category.FIXTURE
            if (APPLIANCE.containsMatchIn(text)) out += Category.APPLIANCE
            if (FLOORING.containsMatchIn(text)) out += Category.FLOORING
            if (DECKING_RAILING.containsMatchIn(text)) out += Category.DECKING_RAILING
            if (PAINT.containsMatchIn(text)) out += Category.PAINT
            if (DRYWALL.containsMatchIn(text)) out += Category.DRYWALL
            if (FRAMING.containsMatchIn(text)) out += Category.FRAMING
            return out
        }

        /** Primary category of a material LINE/task name, or null for consumables/hardware/labour. */
        fun categoryOfText(text: String): Category? {
            if (NON_PRIMARY.containsMatchIn(text)) return null
            // Structural 4x4/6x6 PT support posts belong to FRAMING, not DECKING_RAILING (unless explicitly a railing post)
            if (STRUCTURAL_SUPPORT_POST.containsMatchIn(text) && !text.contains("railing", ignoreCase = true)) {
                return Category.FRAMING
            }
            val cats = categoriesIn(text)
            return listOf(
                Category.FIXTURE, Category.APPLIANCE, Category.FLOORING,
                Category.DECKING_RAILING, Category.PAINT, Category.DRYWALL, Category.FRAMING
            ).firstOrNull { it in cats }
        }

        /** Categories the customer supplies in one clause (limited to the phrase's own noun span). */
        private fun customerCategories(clause: String): Set<Category> {
            val m = LineNamer.customerSuppliedMatch(clause) ?: return emptySet()
            var head = clause.substring(0, m.range.first)
            BOUNDARY.findAll(head).lastOrNull()?.let { head = head.substring(it.range.last + 1) }
            var tail = clause.substring(m.range.last + 1)
            BOUNDARY.find(tail)?.let { tail = tail.substring(0, it.range.first) }
            return categoriesIn(head + " " + m.value + " " + tail)
        }

        fun from(brief: String, effects: AnswerEffects): SupplyContext {
            val customer = mutableSetOf<Category>()
            val contractor = mutableSetOf<Category>()
            for (text in listOf(brief) + effects.notes) {
                for (clause in text.split(CLAUSE_SPLIT)) {
                    if (clause.isBlank()) continue
                    if (CONTRACTOR.containsMatchIn(clause)) {
                        contractor += categoriesIn(clause)
                    } else {
                        customer += customerCategories(clause)
                    }
                }
            }
            val f = effects.flags
            if (f["customer_supplied_fixtures"] == true || f["homeowner_supplies_shower"] == true ||
                f["client_supplies_fixtures"] == true
            ) customer += Category.FIXTURE
            if (f["client_supplies_flooring"] == true) customer += Category.FLOORING
            if (f["client_supplies_decking"] == true || f["customer_supplied_decking"] == true ||
                f["client_supplies_railings"] == true || f["customer_supplied_railings"] == true
            ) customer += Category.DECKING_RAILING
            if (f["client_supplies_drywall"] == true) customer += Category.DRYWALL
            if (f["client_supplies_paint"] == true) customer += Category.PAINT
            if (f["client_supplies_framing"] == true) customer += Category.FRAMING
            if (f["client_supplies_appliances"] == true) customer += Category.APPLIANCE
            if (f["contractor_supplies_fixtures"] == true || f["contractor_supplies_shower"] == true) contractor += Category.FIXTURE
            if (f["contractor_supplies_decking"] == true || f["contractor_supplies_railings"] == true) contractor += Category.DECKING_RAILING
            if (f["contractor_supplies_framing"] == true) contractor += Category.FRAMING
            if (f["contractor_supplies_materials"] == true) contractor += Category.values().toSet()
            return SupplyContext(customer - contractor)
        }
    }
}
