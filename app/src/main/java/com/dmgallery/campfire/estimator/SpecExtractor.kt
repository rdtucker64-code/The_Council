package com.dmgallery.campfire.estimator

import org.json.JSONArray
import org.json.JSONObject

data class SpecExtractionResult(
    val spec: JobSpec,
    val usedModel: Boolean,
    val error: String? = null
)

object BriefFacts {
    fun extract(brief: String): JobSpec = SpecExtractor.extractRegex(brief)
}

object SpecExtractor {

    private val SUPPLIER_CLIENT_REGEX = Regex(
        """\b(?:client|customer|homeowner|owner)\s+(?:is\s+)?(?:supply|supplying|providing|furnish(?:ing|ed)?)\b|\b(?:supplied|provided|furnished)\s+by\s+(?:the\s+)?(?:client|customer|homeowner|owner)\b|\b(?:client|customer|homeowner|owner)[-\s]supplied\b""",
        RegexOption.IGNORE_CASE
    )

    private val KEEP_REGEX = Regex(
        """\b(stay|stays|staying|remain|remains|keep|keeps|keeping|leave|leaves|leaving|left as is|not touching|don't touch|do not touch|as is|reused?|saved?)\b|existing\s+.*?\s+(?:stays?|to\s+remain|reused?)""",
        RegexOption.IGNORE_CASE
    )

    private val REMOVE_REPLACE_REGEX = Regex(
        """\b(replace|replacing|replacement|remove|removing|removal|tear\s*out|tearing\s*out|demo|demolish|relocate|relocating|relocation|move|moving)\b""",
        RegexOption.IGNORE_CASE
    )

    private val RELOCATE_REGEX = Regex(
        """\b(relocate|relocating|relocation|move|moving)\b""",
        RegexOption.IGNORE_CASE
    )

    private val QTY_REGEX = Regex(
        """(\d+(?:\.\d+)?)\s*(sq ?ft|sf|square feet|lf|linear|sheets?|ft)""",
        RegexOption.IGNORE_CASE
    )

    private val DIM_PAIR = Regex(
        """(\d+(?:\.\d+)?)\s*(?:'|ft|foot|feet)?\s*(?:[xX×*]|by)\s*(\d+(?:\.\d+)?)\s*(?:'|ft|foot|feet)?""",
        RegexOption.IGNORE_CASE
    )

    private val CEILING_REGEX = Regex(
        """(\d+(?:\.\d+)?)\s*(?:'|ft|foot|feet)?\s*(?:ceiling|height)""",
        RegexOption.IGNORE_CASE
    )

    fun toCanonicalKey(rawKey: String): String? {
        val k = rawKey.lowercase().trim()
        return when {
            k == "shower.unit" || (k.contains("shower") && (k.contains("unit") || k.contains("stall") || k.contains("surround") || k.contains("pan") || k.contains("enclosure") || k.contains("base"))) -> "shower.unit"
            k == "tub.unit" || k.contains("tub") || k.contains("bathtub") -> "tub.unit"
            k == "vanity.unit" || k.contains("vanity") -> "vanity.unit"
            k == "toilet.unit" || k.contains("toilet") -> "toilet.unit"
            k == "shower" -> "shower.unit"
            k == "shower.valve" || (k.contains("shower") && (k.contains("valve") || k.contains("mixer"))) -> "shower.valve"
            k == "shower.drain" || (k.contains("shower") && k.contains("drain")) -> "shower.drain"
            k == "drywall.patch" || k.contains("drywall") || k.contains("patch") || k.contains("greenboard") || k.contains("sheetrock") || k.contains("backer") -> "drywall.patch"
            k == "paint.walls" || k.contains("paint") || k.contains("repaint") -> "paint.walls"
            k == "site.protection" || k.contains("protection") -> "site.protection"
            else -> null
        }
    }

    /**
     * Deterministic regex pass (BriefFacts). Works offline and guarantees safety net.
     */
    fun extractRegex(brief: String): JobSpec {
        val exclusions = BriefSpecParser.exclusions(brief)
        val items = mutableListOf<WorkItem>()

        // 1. Dimensions
        var roomLength: Double? = null
        var roomWidth: Double? = null
        val dimMatch = DIM_PAIR.find(brief)
        if (dimMatch != null) {
            val d1 = dimMatch.groupValues[1].toDoubleOrNull()
            val d2 = dimMatch.groupValues[2].toDoubleOrNull()
            if (d1 != null && d2 != null) {
                roomLength = maxOf(d1, d2)
                roomWidth = minOf(d1, d2)
            }
        }
        val ceiling = CEILING_REGEX.find(brief)?.groupValues?.get(1)?.toDoubleOrNull()

        // 2. Clauses breakdown
        val clauses = brief.split(Regex("""[.,;\n]+|\band\b""")).map { it.trim() }.filter { it.isNotBlank() }

        // Helper to check if text or clauses have keywords
        fun findClauseFor(vararg words: String): String? =
            clauses.firstOrNull { c -> words.any { c.contains(it, ignoreCase = true) } }

        val lowerBrief = brief.lowercase()

        // ── A: Shower unit / stall ──
        val hasShowerKeyword = lowerBrief.contains("shower") ||
            Regex("""\bshower\s*stall\b""", RegexOption.IGNORE_CASE).containsMatchIn(lowerBrief) ||
            (lowerBrief.contains("surround") && (lowerBrief.contains("bath") || lowerBrief.contains("tub")))

        if (hasShowerKeyword) {
            val showerClause = findClauseFor("shower") ?: clauses.firstOrNull { Regex("""\bshower\s*stall\b""", RegexOption.IGNORE_CASE).containsMatchIn(it) } ?: brief
            val hasClientSupplier = SUPPLIER_CLIENT_REGEX.containsMatchIn(showerClause) ||
                SUPPLIER_CLIENT_REGEX.containsMatchIn(brief)
            val supplier = if (hasClientSupplier) Supplier.CLIENT else Supplier.UNKNOWN

            val action = when {
                REMOVE_REPLACE_REGEX.containsMatchIn(showerClause) -> WorkAction.REPLACE
                lowerBrief.contains("new shower") || lowerBrief.contains("install shower") -> WorkAction.NEW
                lowerBrief.contains("replace") || lowerBrief.contains("demo") -> WorkAction.REPLACE
                else -> WorkAction.REPLACE
            }
            items.add(
                WorkItem(
                    key = "shower.unit",
                    label = "Shower unit",
                    action = action,
                    supplier = supplier,
                    qty = 1.0,
                    unit = "ea",
                    source = Source.BRIEF
                )
            )
        }

        // ── B: Shower mixing valve ──
        if (lowerBrief.contains("valve") || lowerBrief.contains("mixer") || lowerBrief.contains("cartridge")) {
            val valveClause = findClauseFor("valve", "mixer", "cartridge") ?: brief
            val action = when {
                KEEP_REGEX.containsMatchIn(valveClause) -> WorkAction.KEEP
                REMOVE_REPLACE_REGEX.containsMatchIn(valveClause) -> WorkAction.REPLACE
                else -> WorkAction.REPLACE
            }
            items.add(
                WorkItem(
                    key = "shower.valve",
                    label = "Shower valve",
                    action = action,
                    supplier = Supplier.CONTRACTOR,
                    qty = 1.0,
                    unit = "ea",
                    source = Source.BRIEF
                )
            )
        }

        // ── C: Shower drain ──
        if (lowerBrief.contains("drain")) {
            val drainClause = findClauseFor("drain") ?: brief
            val isRelocate = RELOCATE_REGEX.containsMatchIn(drainClause) || RELOCATE_REGEX.containsMatchIn(brief)
            val action = when {
                isRelocate -> WorkAction.REPLACE
                KEEP_REGEX.containsMatchIn(drainClause) -> WorkAction.KEEP
                REMOVE_REPLACE_REGEX.containsMatchIn(drainClause) -> WorkAction.REPLACE
                else -> WorkAction.REPLACE
            }
            items.add(
                WorkItem(
                    key = "shower.drain",
                    label = "Shower drain",
                    action = action,
                    supplier = Supplier.CONTRACTOR,
                    qty = 1.0,
                    unit = "lot",
                    source = Source.BRIEF,
                    note = if (isRelocate) "relocation" else "",
                    details = if (isRelocate) "relocate drain" else ""
                )
            )
        }

        // ── D: Drywall / patch ──
        if (lowerBrief.contains("drywall") || lowerBrief.contains("patch") || lowerBrief.contains("greenboard") || lowerBrief.contains("backer")) {
            val dwClause = findClauseFor("drywall", "patch", "greenboard", "backer") ?: brief
            val qtyMatch = QTY_REGEX.find(dwClause) ?: QTY_REGEX.find(brief)
            val qty = qtyMatch?.groupValues?.get(1)?.toDoubleOrNull()
            val unit = qtyMatch?.groupValues?.get(2)?.lowercase()?.let {
                if (it.contains("sq") || it == "sf") "sqft" else it
            } ?: "sqft"
            items.add(
                WorkItem(
                    key = "drywall.patch",
                    label = "Drywall patch & substrate",
                    action = WorkAction.REPAIR,
                    supplier = Supplier.CONTRACTOR,
                    qty = qty,
                    unit = unit,
                    source = Source.BRIEF
                )
            )
        }

        // ── E: Paint / repaint ──
        if (lowerBrief.contains("paint") || lowerBrief.contains("repaint")) {
            val paintClause = findClauseFor("paint", "repaint") ?: brief
            val qtyMatch = QTY_REGEX.find(paintClause) ?: QTY_REGEX.find(brief)
            val qty = qtyMatch?.groupValues?.get(1)?.toDoubleOrNull()
            items.add(
                WorkItem(
                    key = "paint.walls",
                    label = "Paint walls & prep",
                    action = WorkAction.NEW,
                    supplier = Supplier.CONTRACTOR,
                    qty = qty,
                    unit = "sqft",
                    source = Source.BRIEF
                )
            )
        }

        return JobSpec(
            items = items,
            exclusions = exclusions,
            roomLengthFt = roomLength,
            roomWidthFt = roomWidth,
            ceilingFt = ceiling,
            raw = brief
        )
    }

    /**
     * Merge rule: regex result wins on any field it set. Model only fills blanks and adds items.
     */
    fun merge(regexSpec: JobSpec, modelSpec: JobSpec): JobSpec {
        val mergedItems = mutableListOf<WorkItem>()
        val regexKeys = regexSpec.items.map { it.key }.toSet()

        for (rItem in regexSpec.items) {
            val mItem = modelSpec.item(rItem.key)
            if (mItem != null) {
                mergedItems.add(
                    WorkItem(
                        key = rItem.key,
                        label = if (rItem.label.isNotBlank()) rItem.label else mItem.label,
                        action = rItem.action ?: mItem.action,
                        supplier = if (rItem.supplier != Supplier.UNKNOWN) rItem.supplier else mItem.supplier,
                        qty = rItem.qty ?: mItem.qty,
                        unit = if (rItem.unit.isNotBlank()) rItem.unit else mItem.unit,
                        source = if (rItem.action != null || rItem.supplier != Supplier.UNKNOWN || rItem.qty != null) Source.BRIEF else mItem.source,
                        note = if (rItem.note.isNotBlank()) rItem.note else mItem.note,
                        trade = if (rItem.trade.isNotBlank()) rItem.trade else mItem.trade,
                        location = if (rItem.location.isNotBlank()) rItem.location else mItem.location,
                        details = if (rItem.details.isNotBlank()) rItem.details else mItem.details,
                        stated = if (rItem.stated.isNotBlank()) rItem.stated else mItem.stated
                    )
                )
            } else {
                mergedItems.add(rItem)
            }
        }

        for (mItem in modelSpec.items) {
            val canonicalKey = toCanonicalKey(mItem.key)
            val finalKey = canonicalKey ?: mItem.key
            if (finalKey !in regexKeys && mergedItems.none { it.key == finalKey }) {
                mergedItems.add(mItem.copy(key = finalKey, source = Source.BRIEF))
            }
        }

        return JobSpec(
            items = mergedItems,
            exclusions = regexSpec.exclusions + modelSpec.exclusions,
            roomLengthFt = regexSpec.roomLengthFt ?: modelSpec.roomLengthFt,
            roomWidthFt = regexSpec.roomWidthFt ?: modelSpec.roomWidthFt,
            ceilingFt = regexSpec.ceilingFt ?: modelSpec.ceilingFt,
            raw = regexSpec.raw
        )
    }

    /**
     * Full two-layer extraction: Regex first, then LLM pass if available.
     */
    suspend fun extract(
        brief: String,
        session: LlmSession? = null,
        photoPaths: List<String> = emptyList(),
        enableVision: Boolean = true
    ): SpecExtractionResult {
        val regexSpec = extractRegex(brief)
        if (session == null || brief.isBlank()) {
            return SpecExtractionResult(regexSpec, usedModel = false)
        }

        return try {
            val photoPath = if (enableVision && photoPaths.isNotEmpty()) photoPaths.first() else null
            val parsed = WorkItemExtractor.extract(brief, session, photoPath)

            val modelItems = parsed.items.map { item ->
                val canonicalKey = toCanonicalKey(item.label) ?: toCanonicalKey(item.key)
                val key = canonicalKey ?: regexSpec.keyFor(item.label, item.trade)
                item.copy(key = key, source = Source.BRIEF)
            }

            val modelSpec = JobSpec(
                items = modelItems,
                exclusions = parsed.exclusions,
                roomLengthFt = parsed.lengthFt,
                roomWidthFt = parsed.widthFt,
                ceilingFt = parsed.ceilingFt,
                raw = brief
            )

            val merged = merge(regexSpec, modelSpec)
            SpecExtractionResult(merged, usedModel = true)
        } catch (t: Throwable) {
            SpecExtractionResult(
                spec = regexSpec,
                usedModel = true,
                error = t.message ?: "Model parsing failed; using deterministic regex extraction"
            )
        }
    }
}
