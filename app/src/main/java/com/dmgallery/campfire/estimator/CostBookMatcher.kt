package com.dmgallery.campfire.estimator

import kotlinx.coroutines.flow.first

/**
 * RECEIPT COST-BOOK MATCHER & UNIT CONVERTER
 * ─────────────────────────────────────────────────────────────────────────────
 * Matches takeoff/catalog material lines against the contractor's offline
 * [CostBookEntity] entries using token-overlap scoring (prioritizing an explicit
 * short [searchTerm] when provided) and performs reasonable unit conversions
 * (e.g. balusters lf -> ea at 4 in. max code spacing, board/rail lf -> ea when
 * the receipt specifies piece length, sqft -> 4x8 sheet or 100-sqft square).
 *
 * When no entry meets the minimum match threshold or units cannot be safely
 * converted, returns null so the caller marks the line `priceUnverified = true`
 * rather than letting an unverified price pass quietly.
 */
object CostBookMatcher {

    data class PriceMatch(
        val matchedEntry: CostBookEntity,
        val unitCost: Double,
        val effectiveQty: Double,
        val effectiveUnit: String,
        val score: Double,
        val convertedFromUnit: String? = null
    )

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "from", "into", "per", "new", "old", "all",
        "existing", "standard", "premium", "heavy", "duty", "exterior", "interior",
        "install", "installation", "replace", "replacement", "supply", "supplied",
        "materials", "material", "supplies", "hardware", "components", "allowance",
        "client", "contractor", "grade", "style", "type", "size", "approx"
    )

    private val DIMENSION_TOKEN = Regex("""^\d+(?:\.\d+)?x\d+(?:\.\d+)?$""")
    private val BOARD_LENGTH_FT = Regex("""\b(\d+(?:\.\d+)?)\s*(?:ft|foot|feet|')\b""", RegexOption.IGNORE_CASE)

    fun canonicalUnit(raw: String): String {
        return when (raw.trim().lowercase()) {
            "ea", "each", "pc", "pcs", "piece", "pieces", "unit", "units", "count" -> "ea"
            "lf", "lnft", "lin ft", "linft", "linear ft", "linear feet", "ft", "feet", "foot" -> "lf"
            "sqft", "sq ft", "sf", "sq.ft", "square feet", "square foot" -> "sqft"
            "sheet", "sheets", "panel", "panels", "board", "boards" -> "sheet"
            "sq", "square", "squares" -> "sq"
            "gal", "gallon", "gallons" -> "gal"
            "roll", "rolls" -> "roll"
            "bag", "bags" -> "bag"
            "box", "boxes" -> "box"
            "pack", "packs", "pkg", "pkgs" -> "pack"
            "carton", "cartons", "case", "cases" -> "carton"
            "lb", "lbs", "pound", "pounds" -> "lbs"
            "lot", "lump", "ls" -> "lot"
            else -> raw.trim().lowercase()
        }
    }

    private fun tokenize(text: String): Set<String> {
        return text.lowercase()
            .replace("'", " ft ")
            .split(Regex("""[^a-z0-9]+"""))
            .map { stem(it) }
            .filter { it.length >= 2 && it !in STOP_WORDS }
            .toSet()
    }

    private fun stem(token: String): String {
        return when {
            token.length > 4 && token.endsWith("ies") -> token.dropLast(3) + "y"
            token.length > 4 && token.endsWith("es") && !token.endsWith("ses") -> token.dropLast(2)
            token.length > 3 && token.endsWith("s") && !token.endsWith("ss") -> token.dropLast(1)
            else -> token
        }
    }

    /**
     * Loads all priced entries from [costBookDao] once per breakdown pass.
     */
    suspend fun loadPricedEntries(costBookDao: CostBookDao): List<CostBookEntity> {
        return try {
            costBookDao.observeAll().first().filter { it.lastUnitCost > 0.0 || it.medianUnitCost > 0.0 }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * Scores [entries] against [searchTerm] (weighted 2x) and [itemDescription] (weighted 1x),
     * then validates or converts units between [requestedUnit] and the matched entry's unit.
     */
    fun match(
        searchTerm: String?,
        itemDescription: String,
        requestedQty: Double,
        requestedUnit: String,
        entries: List<CostBookEntity>
    ): PriceMatch? {
        if (entries.isEmpty()) return null
        if (LineNamer.isCustomerSupplied(itemDescription)) {
            return null
        }

        val queryText = "${searchTerm.orEmpty()} $itemDescription"
        val isHardwareQuery = ScopeCostCalculator.isHardwareOrAccessoryOnlyTask(queryText)

        val searchTokens = if (!searchTerm.isNullOrBlank()) tokenize(searchTerm) else emptySet()
        val descTokens = tokenize(itemDescription)
        val queryTokens = if (searchTokens.isNotEmpty()) searchTokens else descTokens
        if (queryTokens.isEmpty()) return null

        val queryDims = (searchTokens + descTokens).filter { DIMENSION_TOKEN.matches(it) }.toSet()
        val reqUnit = canonicalUnit(requestedUnit)

        // 0. Exact canonical key lookup first when searchTerm or description matches a CostBook key directly
        val normKeyCandidate = (searchTerm?.takeIf { it.isNotBlank() } ?: itemDescription)
            .trim().lowercase().replace(Regex("""[^a-z0-9]+"""), "_").trim('_')
        if (normKeyCandidate.isNotBlank()) {
            val exactEntry = entries.firstOrNull { it.key.equals(normKeyCandidate, ignoreCase = true) }
            if (exactEntry != null) {
                val entryPrice = exactEntry.lastUnitCost.takeIf { it > 0.0 } ?: exactEntry.medianUnitCost.takeIf { it > 0.0 }
                if (entryPrice != null) {
                    val entryUnit = canonicalUnit(exactEntry.unit)
                    val converted = convertUnits(
                        itemText = "$itemDescription ${searchTerm.orEmpty()} ${exactEntry.canonicalName}",
                        requestedQty = requestedQty,
                        requestedUnit = reqUnit,
                        entryUnit = entryUnit,
                        entryName = exactEntry.canonicalName,
                        entryPrice = entryPrice
                    )
                    if (converted != null) {
                        return PriceMatch(
                            matchedEntry = exactEntry,
                            unitCost = converted.unitCost,
                            effectiveQty = converted.qty,
                            effectiveUnit = converted.unit,
                            score = 1.50,
                            convertedFromUnit = if (converted.unit != reqUnit) reqUnit else null
                        )
                    }
                }
            }
        }

        var bestMatch: PriceMatch? = null

        for (entry in entries) {
            val entryPrice = entry.lastUnitCost.takeIf { it > 0.0 }
                ?: entry.medianUnitCost.takeIf { it > 0.0 }
                ?: continue

            if (isHardwareQuery && ScopeCostCalculator.isDoorOrWindowUnitDescription(entry.canonicalName)) {
                continue
            }

            val entryTokens = tokenize(entry.canonicalName + " " + entry.key.replace('_', ' '))
            if (entryTokens.isEmpty()) continue

            // If both query and entry specify an explicit dimension (e.g. 36x60 vs 28x45), require it to match
            val entryDims = entryTokens.filter { DIMENSION_TOKEN.matches(it) }.toSet()
            if (queryDims.isNotEmpty() && entryDims.isNotEmpty() && queryDims.intersect(entryDims).isEmpty()) {
                continue
            }

            // Weighted token overlap: searchTerm tokens worth 2.0, description-only tokens worth 1.0
            var matchedWeight = 0.0
            var totalWeight = 0.0
            var matchedCount = 0
            for (tok in queryTokens) {
                val w = if (tok in searchTokens) 2.0 else 1.0
                totalWeight += w
                if (tok in entryTokens || entryTokens.any { it.startsWith(tok) || (tok.length >= 4 && tok.startsWith(it) && it.length >= 4) }) {
                    matchedWeight += w
                    matchedCount++
                }
            }
            if (totalWeight <= 0.0 || matchedWeight <= 0.0) continue

            val queryScore = matchedWeight / totalWeight
            // Also check receipt-name coverage so concise receipt names (e.g. "Cement Backer Board")
            // match verbose generated descriptions when >= 2 tokens match.
            val entryNameTokens = tokenize(entry.canonicalName)
            val entryMatched = entryNameTokens.count { et ->
                et in queryTokens || queryTokens.any { qt -> et.startsWith(qt) || (qt.length >= 4 && qt.startsWith(et) && et.length >= 4) }
            }
            val entryCoverage = if (entryNameTokens.isNotEmpty() && entryMatched >= 2) {
                (entryMatched.toDouble() / entryNameTokens.size) * 0.90
            } else 0.0

            var score = maxOf(queryScore, entryCoverage)
            // Dimension match bonus
            if (queryDims.isNotEmpty() && queryDims.intersect(entryDims).isNotEmpty()) {
                score = (score + 0.25).coerceAtMost(1.25)
            }
            // Minimum threshold so single weak coincidental words never false-match
            if (score < 0.50 || (matchedCount < 2 && queryTokens.size >= 2 && score < 0.75)) continue

            val entryUnit = canonicalUnit(entry.unit)
            val converted = convertUnits(
                itemText = "$itemDescription ${searchTerm.orEmpty()} ${entry.canonicalName}",
                requestedQty = requestedQty,
                requestedUnit = reqUnit,
                entryUnit = entryUnit,
                entryName = entry.canonicalName,
                entryPrice = entryPrice
            ) ?: continue

            val candidate = PriceMatch(
                matchedEntry = entry,
                unitCost = converted.unitCost,
                effectiveQty = converted.qty,
                effectiveUnit = converted.unit,
                score = score,
                convertedFromUnit = if (converted.unit != reqUnit) reqUnit else null
            )

            if (bestMatch == null ||
                candidate.score > bestMatch.score + 0.01 ||
                (Math.abs(candidate.score - bestMatch.score) <= 0.01 && entry.sampleCount > bestMatch.matchedEntry.sampleCount)
            ) {
                bestMatch = candidate
            }
        }

        return bestMatch
    }

    private data class ConvertedPrice(
        val qty: Double,
        val unit: String,
        val unitCost: Double
    )

    private fun convertUnits(
        itemText: String,
        requestedQty: Double,
        requestedUnit: String,
        entryUnit: String,
        entryName: String,
        entryPrice: Double
    ): ConvertedPrice? {
        if (requestedUnit == entryUnit) {
            return ConvertedPrice(requestedQty, requestedUnit, entryPrice)
        }

        val lower = itemText.lowercase()
        val safeQty = requestedQty.coerceAtLeast(0.0)

        // 1. Balusters / spindles / pickets: lf <-> ea at standard 4 in. max spacing (~3 per lf)
        val isBaluster = lower.contains("baluster") || lower.contains("balluster") ||
            lower.contains("spindle") || lower.contains("picket")
        if (isBaluster) {
            if (requestedUnit == "lf" && entryUnit == "ea") {
                val count = if (safeQty > 0.0) Math.ceil(safeQty * 3.0) else 0.0
                return ConvertedPrice(count, "ea", entryPrice)
            }
            if (requestedUnit == "ea" && entryUnit == "lf") {
                val lf = if (safeQty > 0.0) Money.round(safeQty / 3.0) else 0.0
                return ConvertedPrice(lf, "lf", entryPrice)
            }
        }

        // 2. Linear-foot material matched against fixed-length piece/kit receipt (e.g. "8 ft rail", "6 ft railing section")
        if (requestedUnit == "lf" && entryUnit == "ea") {
            val lenFt = BOARD_LENGTH_FT.find(entryName)?.groupValues?.get(1)?.toDoubleOrNull()
            if (lenFt != null && lenFt in 4.0..20.0) {
                val pieces = if (safeQty > 0.0) Math.ceil(safeQty / lenFt) else 0.0
                return ConvertedPrice(pieces, "ea", entryPrice)
            }
        }
        if (requestedUnit == "ea" && entryUnit == "lf") {
            val lenFt = BOARD_LENGTH_FT.find(itemText)?.groupValues?.get(1)?.toDoubleOrNull()
            if (lenFt != null && lenFt in 4.0..20.0) {
                val totalLf = if (safeQty > 0.0) Money.round(safeQty * lenFt) else 0.0
                return ConvertedPrice(totalLf, "lf", entryPrice)
            }
        }

        // 3. Sheet goods: sqft -> 4x8 sheet (32 sqft)
        if (requestedUnit == "sqft" && entryUnit == "sheet") {
            val sheets = if (safeQty > 0.0) Math.ceil(safeQty / 32.0) else 0.0
            return ConvertedPrice(sheets, "sheet", entryPrice)
        }
        if (requestedUnit == "sheet" && entryUnit == "sqft") {
            val sqft = if (safeQty > 0.0) Money.round(safeQty * 32.0) else 0.0
            return ConvertedPrice(sqft, "sqft", entryPrice)
        }

        // 4. Squares (roofing/siding): sqft <-> sq (100 sqft)
        if (requestedUnit == "sqft" && entryUnit == "sq") {
            val squares = if (safeQty > 0.0) Math.ceil(safeQty / 100.0) else 0.0
            return ConvertedPrice(squares, "sq", entryPrice)
        }
        if (requestedUnit == "sq" && entryUnit == "sqft") {
            val sqft = if (safeQty > 0.0) Money.round(safeQty * 100.0) else 0.0
            return ConvertedPrice(sqft, "sqft", entryPrice)
        }

        // Incompatible units: reject rather than billing a wrong-unit price
        return null
    }
}
