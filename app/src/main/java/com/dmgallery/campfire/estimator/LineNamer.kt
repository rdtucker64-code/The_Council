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

        // 2. Remove client-supplied tags or track client-supplied status
        val isClientSupplied = lower.contains("client supplied") || lower.contains("supplied by client") || lower.contains("client-supplied")

        // 3. Strip redundant parenthetical annotations
        s = s.replace(Regex("""\(\s*1\s*bag\s*per\s*deck\s*block\s*\)""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""\(\s*client\s*supplied\s*\)""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""\(\s*supplied\s*by\s*client\s*\)""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""\(\s*\d+(?:\.\d+)?\s*(?:hrs?|hours?)[^)]*\)""", RegexOption.IGNORE_CASE), "")

        // 4. For all remaining parentheses or brackets, remove the delimiter characters
        s = s.replace("(", " ").replace(")", " ").replace("[", " ").replace("]", " ")

        // 5. Remove internal repeated phrases or boilerplate tags
        s = s.replace(Regex("""\bclient supplied\b""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""\bsupplied by client\b""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""\bclient-supplied\b""", RegexOption.IGNORE_CASE), "")

        // 6. Collapse whitespace and trim leading/trailing punctuation
        s = s.replace(Regex("""\s+"""), " ").trim()
        s = s.trim(',', '-', ':', ';', '/', '\\', '.')

        // If it was client supplied, append a clean suffix
        if (isClientSupplied && !s.contains("Client Supplied", ignoreCase = true)) {
            s = if (s.isBlank()) "Client Supplied Material" else "$s - Client Supplied"
        }

        // Special case: canonicalize standard framing lumber rafters/beams/ledgers
        val lk = parseLumberKey(s)
        if (lk != null && (s.contains("framing lumber", ignoreCase = true) ||
                    s.contains("kiln-dried", ignoreCase = true) ||
                    s.endsWith("rafters", ignoreCase = true) ||
                    s.endsWith("beam", ignoreCase = true) ||
                    s.endsWith("ledger", ignoreCase = true))
        ) {
            return if (isClientSupplied) "${lk.canonicalName} - Client Supplied" else lk.canonicalName
        }

        return s.ifBlank { "Materials & Supplies" }
    }

    /**
     * Parses nominal lumber dimensions (e.g. 2x8, 2x4, 2x6, 4x4) and stock length (e.g. 8ft, 10ft).
     * Excludes sheet goods, panels, drywall, backer board, and fractional dimensions (1/2, 5/8, etc.).
     */
    fun parseLumberKey(desc: String): LumberKey? {
        val lower = desc.lowercase()

        // Sheet goods, panels, drywall, cement board, underlayment, and sheathing are NOT lumber
        if (lower.contains("sheet") || lower.contains("drywall") || lower.contains("backer") ||
            lower.contains("greenboard") || lower.contains("cement") || lower.contains("plywood") ||
            lower.contains("osb") || lower.contains("panel") || lower.contains("underlayment") ||
            lower.contains("sheath") || lower.contains("sheathing")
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
            d.contains("painter's caulk") || d.contains("painters caulk") || d.contains("acrylic latex") && d.contains("caulk") -> "incidental_painters_caulk"
            else -> null
        }
    }
}
