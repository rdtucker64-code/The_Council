package com.dmgallery.campfire.estimator.receipts

import com.dmgallery.campfire.estimator.Money

/**
 * RECEIPT PARSING — v2
 * ─────────────────────────────────────────────────────────────────────────────
 * v1 handled a clean thermal receipt from one store and fell over on everything
 * else. The failures found in practice:
 *
 *   - item names wrapping onto a second line ("2X8 X 12'" / "PT LUMBER   16.90")
 *     were read as two items, the first with no price
 *   - "2 X 4 X 8 SPF STUD" was read as quantity 2 of a $4x8 product, because a
 *     leading number was assumed to be a count. Dimensional lumber breaks that
 *   - bottle deposits were counted as sales tax
 *   - discount and return lines were added instead of subtracted
 *   - "TOTAL" matched before "SUBTOTAL" on some layouts, so the total became the
 *     subtotal
 *   - European/Canadian decimal commas produced numbers off by 100x
 *
 * This version fixes those and, crucially, reports what it did. Everything the
 * parser is unsure about lands in `diagnostics` so the review screen can show real
 * reasons instead of a bare percentage.
 *
 * Totals remain authoritative: they are read from the printed figures and are
 * never computed from items. Items are checked *against* them.
 */

data class ParsedReceipt(
    val vendor: String = "",
    val items: List<ParsedItem> = emptyList(),
    val subtotal: Double = 0.0,
    val salesTax: Double = 0.0,
    val otherFees: Double = 0.0,
    val deposits: Double = 0.0,
    val discounts: Double = 0.0,
    val total: Double = 0.0,
    val confidence: Double = 0.0,
    /** Backwards-compatible: sales tax only. Kept so existing call sites compile. */
    val tax: Double = 0.0,
    val unresolved: List<String> = emptyList(),
    /** Every OCR line, so the review screen can show what the camera saw. */
    val rawLines: List<String> = emptyList(),
    /** Human-readable notes about what the parser struggled with. */
    val diagnostics: List<String> = emptyList()
)

data class ParsedItem(
    val rawText: String,
    val description: String,
    val qty: Double,
    val unit: String,
    val unitPrice: Double,
    val lineTotal: Double,
    val costKey: String? = null,
    val negative: Boolean = false,
    val discount: Double = 0.0,
    val originalUnitPrice: Double? = null
) {
    fun isInconsistent(tolerance: Double = 0.02): Boolean {
        if (qty <= 0.0 || unitPrice <= 0.0) return false
        return kotlin.math.abs(qty * unitPrice - lineTotal) > tolerance
    }
}

object ReceiptParser {

    // ─── Number handling ─────────────────────────────────────────────────────

    /**
     * Money token. Requires a decimal separator followed by exactly two digits,
     * which is what stops "2X4X8" and "16.90" being confused with quantities.
     */
    private val MONEY = Regex("""(?:-|\()?\$?\s?\d{1,5}[.,]\s*(?:\d{2}|\d\s?[oOaAeE]|[oOaAeE]{1,2}|\d{1})\)?""")

    private val TRAILING_MONEY = Regex("""(.*?)[\s.\-](\(?-?\$?\s?\d{1,5}[.,]\s*(?:\d{2}|\d\s?[oOaAeE]|[oOaAeE]{1,2}|\d{1})\)?)\s*(?:[A-Za-z*T#~>/\\-]|[0-9]\b)?\s*$""")

    private val TABLE_ITEM_LINE = Regex(
        """^([A-Za-z0-9\-]+)\s+(?:(\d{1,3})\s+)?\$?(\d{1,5}[.,]\d{2})\s+\$?(\d{1,5}[.,]\d{2})(?:\s*[A-Z*T0-9]{0,2})?$"""
    )

    private val QTY_AT_PRICE = Regex(
        """(\d+(?:\.\d+)?)\s*(?:@|x|X)\s*\$?\s?(\d{1,5}[.,]\s*(?:\d{2}|\d\s?[oOaAeE]|[oOaAeE]{1,2}|\d{1}))""",
        RegexOption.IGNORE_CASE
    )

    /** "2 @ 4.99 EA" style already covered; this is a bare leading count. */
    private val LEADING_QTY = Regex("""^(\d{1,3})\s+(?=[A-Z])""")

    /**
     * Dimensional lumber and product codes that LOOK like a leading quantity but
     * aren't: "2X4X8", "2 X 4 X 8 SPF", "3/4 PLY", "6" PLATE".
     */
    private val DIMENSIONAL = Regex(
        """^\d+\s*[xX×]\s*\d+(\s*[xX×]\s*\d+)?|^\d+/\d+|^\d+\s*["']\s|^\d+\s*(?:pc|pk|ct|ea)\b""",
        RegexOption.IGNORE_CASE
    )

    // ─── Line classifiers ────────────────────────────────────────────────────

    private val SUBTOTAL = Regex("""^\s*(sub\s*-?\s*total|sub\s*-?\s*to[ta0]*l|sue\s*-?\s*total|sbl\s*-?\s*total|sab\s*-?\s*total|sul\s*-?\s*total|suh\s*-?to[ta0]*l|su8\s*-?to[ta0]*l|salota|sbtotal|subt0tal)\b""", RegexOption.IGNORE_CASE)
    private val GRAND_TOTAL = Regex(
        """^\s*(grand\s*total|total\s*due|balance\s*due|amount\s*due|total\s*sale)""",
        RegexOption.IGNORE_CASE
    )
    private val TOTAL = Regex("""(?:^\s*|\binvoice\s+\d+\s+)(total|totel|totl|toial|totai|t[o0][t1il][aeo0][t1il])\b""", RegexOption.IGNORE_CASE)

    private val PAYMENT_FOOTER_PATTERNS = listOf(
        Regex("""\bX{4,16}\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(usd\$|cad\$|auth\s*code|auth\s*mode|entry\s*mode|merchant\s*id|terminal\s*id|aid\s*:|aid\s+a000|policy\s*expires|policy\s*definitions|credit\s*card|debit\s*card|mastercard|visa|amex|discover|thd\s*plcc)\b""", RegexOption.IGNORE_CASE)
    )

    private fun isPaymentOrFooterLine(line: String): Boolean {
        val s = line.trim()
        if (s.isEmpty()) return true
        if (PAYMENT_FOOTER_PATTERNS.any { it.containsMatchIn(s) }) return true
        if (s.contains("HOME DEPOT", ignoreCase = true) && Regex("""\d{4}""").containsMatchIn(s)) return true
        return false
    }

    private fun filterInvalidItemPrices(
        items: List<ParsedItem>,
        subtotal: Double,
        salesTax: Double,
        total: Double
    ): List<ParsedItem> {
        if (items.isEmpty()) return items

        val tenderKeywords = Regex("""\b(home\s*depot|lowe's|visa|mastercard|card|usd|account|subtotal|total|tax|auth|approval|aid)\b""", RegexOption.IGNORE_CASE)

        return items.filter { item ->
            val price = item.lineTotal
            val desc = item.description.lowercase()
            val isTotalOrTenderWord = tenderKeywords.containsMatchIn(desc) ||
                Regex("""\b(total|totel|totl|toial|subtotal|sub-total|balance|due|tender|card|cash|payment)\b""").containsMatchIn(desc)

            if (total > 0.0 && kotlin.math.abs(price - total) <= 0.05) {
                if (items.size > 1 || isTotalOrTenderWord) return@filter false
            }

            if (subtotal > 0.0 && kotlin.math.abs(price - subtotal) <= 0.05) {
                if (isTotalOrTenderWord) return@filter false
            }

            if (isTotalOrTenderWord && price > 20.0) {
                return@filter false
            }

            true
        }
    }

    /** Real sales tax. */
    private val SALES_TAX = Regex(
        """^\s*(sales\s*)?(tax|taxes|vat|hst|gst|pst|tak|tay|ta%)\b|\bstate\s*tax\b|\bcounty\s*tax\b|\bcity\s*tax\b|\btotal\s*tax\b""",
        RegexOption.IGNORE_CASE
    )
    /** Not tax, but sits in the same region of the receipt. */
    private val OTHER_FEE = Regex(
        """^\s*(fee|fees|surcharge|delivery|freight|service\s*charge|environmental|recycling|bag\s*charge|core\s*charge|\bcore\b)\b""",
        RegexOption.IGNORE_CASE
    )
    private val DEPOSIT = Regex(
        """^\s*(deposit|dep|bottle\s*deposit|can\s*deposit|crv|redemption)\b""", RegexOption.IGNORE_CASE
    )
    private val DISCOUNT = Regex(
        """^\s*(discount|savings|saved|coupon|promo|rebate|markdown|price\s*adjust|contractor\s*price)\b""",
        RegexOption.IGNORE_CASE
    )
    private val RETURN = Regex("""^\s*(return|refund)\b""", RegexOption.IGNORE_CASE)

    private val NOISE = listOf(
        Regex("""^\s*(sale|sal[.,]e|sales?\s*#|trans\s*#|trns\s*#|trens\s*#|customer\s*code|tap\s*refid|chip\s*refid|aid\s*:|apl\s*:|tsi\s*:|authcd|m/c)\b""", RegexOption.IGNORE_CASE),
        Regex("""^\s*(thank\s*you|thanks\s*for|have\s*a\s+(nice|great)\s*day|save\s*\$|your\s* Savings)""", RegexOption.IGNORE_CASE),
        Regex("""^\s*(cash|change|tender|payment|card|visa|mastercard|amex|discover|debit|credit|chip|swipe)\b""", RegexOption.IGNORE_CASE),
        Regex("""^\s*(auth|approval|ref|invoice|receipt|trans|transaction|terminal|trace|store|register|cashier|clerk|operator|server)\b\s*[#:]?\s*\w*""", RegexOption.IGNORE_CASE),
        Regex("""^\s*\d{1,2}[/-]\d{1,2}[/-]\d{2,4}"""),
        Regex("""^\s*\d{1,2}:\d{2}\s*(:?\d{2})?\s*(am|pm)?""", RegexOption.IGNORE_CASE),
        Regex("""^\s*(item|qty|description|price|amount|total\s*qty|uom)\s+(item|qty|description|price|amount|uom)""", RegexOption.IGNORE_CASE),
        Regex("""^\s*(phone|tel|www\.|https?:|@|store\s*#|manager)""", RegexOption.IGNORE_CASE),
        Regex("""^\s*[#*=~_-]{3,}\s*$"""),
        Regex("""^\s*(points|rewards|member|account|loyalty|survey|review\s*us)\b""", RegexOption.IGNORE_CASE),
        Regex("""^\s*(open|close|hours|mon|tue|wed|thu|fri|sat|sun)\b.*?:""", RegexOption.IGNORE_CASE),
        Regex("""^\s*\d+\s+(items?|units?)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(replacement if defective|lifetime replacement|\d+\s*(?:day|yr|year|mo|month)\s*replacement)\b""", RegexOption.IGNORE_CASE),
        Regex("""^\s*Item\s+Qty\s+Price\s+Total\b""", RegexOption.IGNORE_CASE),
        Regex("""^\s*[*]{3,}\s+[*]{3,}\s+[*]{3,}\s+[*]{3,}"""),
        Regex("""\bOnline Order Store Pick-up Receipt\b""", RegexOption.IGNORE_CASE),
        Regex("""\bOrder\s+(?:t#|#|\d+)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(fait/ept|part/ept|part/description|ext\s*price|qty\s*line)\b""", RegexOption.IGNORE_CASE)
    )

    private val KNOWN_VENDORS = listOf(
        "home depot", "the home depot", "lowe's", "lowes", "harbor freight",
        "menards", "ace hardware", "true value", "84 lumber", "builders firstsource",
        "grainger", "fastenal", "walmart", "target", "best buy", "amazon",
        "ferguson", "sherwin", "benjamin moore", "hd supply", "white cap",
        "mclendon", "hammond lumber", "eldredge", "curtis lumber", "parr lumber",
        "advance auto", "advance auto parts", "carquest", "carquest auto parts"
    )

    fun sanitizeOcrLine(line: String): String {
        val s = line.trim()
        if (s.isEmpty()) return s

        return s.replace(Regex("""\bLO[JWV]E['’`]?S\b""", RegexOption.IGNORE_CASE), "LOWE'S")
            .replace(Regex("""\bLONE['’`]?S\b""", RegexOption.IGNORE_CASE), "LOWE'S")
            .replace(Regex("""\bLOWE['’`]?S\s+HODE\b""", RegexOption.IGNORE_CASE), "LOWE'S HOME")
            .replace(Regex("""\b1OTAL\b""", RegexOption.IGNORE_CASE), "TOTAL")
            .replace(Regex("""\bIOTAL\b""", RegexOption.IGNORE_CASE), "TOTAL")
            .replace(Regex("""\bINUOICE\b""", RegexOption.IGNORE_CASE), "INVOICE")
            .replace(Regex("""\bINVDICE\b""", RegexOption.IGNORE_CASE), "INVOICE")
            .replace(Regex("""^\s*SAL[.,]?E\.?\s*$""", RegexOption.IGNORE_CASE), "SALE")
            .replace(Regex("""\bSUBTOTAL\s*[:.;,]+\s*""", RegexOption.IGNORE_CASE), "SUBTOTAL: ")
            .replace(Regex("""\bSUETOTAL\b""", RegexOption.IGNORE_CASE), "SUBTOTAL")
            .replace(Regex("""\bSUE\s*TOTAL\b""", RegexOption.IGNORE_CASE), "SUBTOTAL")
            .replace(Regex("""\bSUB\s+TOTAL\b""", RegexOption.IGNORE_CASE), "SUBTOTAL")
            .replace(Regex("""\bSUB-TOTAL\b""", RegexOption.IGNORE_CASE), "SUBTOTAL")
            .replace(Regex("""\bGRAND\s+TOTAL\b""", RegexOption.IGNORE_CASE), "TOTAL")
            .replace(Regex("""\bTOTAL\s+DUE\b""", RegexOption.IGNORE_CASE), "TOTAL")
            .replace(Regex("""\bBALANCE\s+DUE\b""", RegexOption.IGNORE_CASE), "TOTAL")
            .replace(Regex("""\bAMOUNT\s+DUE\b""", RegexOption.IGNORE_CASE), "TOTAL")
            .replace(Regex("""\bLOVES\b""", RegexOption.IGNORE_CASE), "LOWE'S")
            .replace(Regex("""\bLOWES\b""", RegexOption.IGNORE_CASE), "LOWE'S")
            .replace(Regex("""\bLOWE\s+S\b""", RegexOption.IGNORE_CASE), "LOWE'S")
            .replace(Regex("""\bTAXES\b""", RegexOption.IGNORE_CASE), "TAX")
            .replace(Regex("""\bSVT\b""", RegexOption.IGNORE_CASE), "TAX")
            .replace(Regex("""\bTAY\b""", RegexOption.IGNORE_CASE), "TAX")
            .replace(Regex("""\bSU[HB8][TTO0][O0A-Z.]*\b""", RegexOption.IGNORE_CASE), "SUBTOTAL")
            .replace(Regex("""\bTA[K%Y]\b""", RegexOption.IGNORE_CASE), "TAX")
            .replace(Regex("""\bTOT[EAOI01]+L?\b""", RegexOption.IGNORE_CASE), "TOTAL")
            .replace(Regex("""\bREE[.\s]*\d+""", RegexOption.IGNORE_CASE), "REF#")
            .replace(Regex("""\b<ARQUEST\b""", RegexOption.IGNORE_CASE), "CARQUEST")
    }

    // ─── Entry point ─────────────────────────────────────────────────────────

    private fun premergeDetachedPrices(lines: List<String>): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        val priceRegex = Regex("""^\(?\$?\s?(\d{1,5}[.,]\d{2})\)?\s*([A-Za-z*T#~>/\\-]|[0-9]\b)?\s*$""", RegexOption.IGNORE_CASE)
        val partCodeRegex = Regex("""^\d{1,2}\s+[A-Za-z0-9.]{2,5}\s+[A-Za-z0-9\-]{3,14}$""", RegexOption.IGNORE_CASE)

        while (i < lines.size) {
            val line = lines[i]
            if (priceRegex.matches(line) && i + 1 < lines.size && partCodeRegex.matches(lines[i + 1])) {
                out.add("${lines[i + 1]}  $line")
                i += 2
                continue
            }
            out.add(line)
            i++
        }
        return out
    }

    fun parse(ocr: OcrResult): ParsedReceipt {
        val diagnostics = mutableListOf<String>()
        val sanitized = ocr.lines.map { sanitizeOcrLine(it) }.filter { it.isNotEmpty() }
        val rawLines = premergeDetachedPrices(sanitized)
        if (rawLines.isEmpty()) {
            return ParsedReceipt(rawLines = emptyList(), diagnostics = listOf("No text found in image."))
        }

        val decimalComma = detectDecimalComma(rawLines)
        if (decimalComma) diagnostics += "Detected comma decimal separator (e.g. 4,99)."

        val vendor = detectVendor(rawLines)
        val merged = mergeContinuationLines(rawLines, vendor)

        val items = mutableListOf<ParsedItem>()
        val unresolved = mutableListOf<String>()
        var subtotal = 0.0
        var salesTax = 0.0
        var otherFees = 0.0
        var deposits = 0.0
        var discounts = 0.0
        var total = 0.0
        var sawSubtotal = false
        var sawTotal = false
        var subtotalLineIndex = -1
        var totalLineIndex = -1

        // ── pass 1: classified totals first, so an item can never be mistaken
        //             for one and vice versa
        for (i in merged.indices) {
            val line = merged[i]
            val amount = lastMoney(line, decimalComma) ?: continue

            when {
                SUBTOTAL.containsMatchIn(line) -> {
                    if (!sawSubtotal) { subtotal = amount; sawSubtotal = true }
                    if (subtotalLineIndex < 0) subtotalLineIndex = i
                }
                SALES_TAX.containsMatchIn(line) -> {
                    salesTax += amount
                }
                GRAND_TOTAL.containsMatchIn(line) || TOTAL.containsMatchIn(line) -> {
                    total = amount
                    sawTotal = true
                    totalLineIndex = maxOf(totalLineIndex, i)
                }
                DEPOSIT.containsMatchIn(line) -> deposits += amount
                DISCOUNT.containsMatchIn(line) || RETURN.containsMatchIn(line) -> {
                    discounts += kotlin.math.abs(amount)
                }
            }
        }

        // Implicit subtotal if total & tax are known
        if (subtotal == 0.0 && total > 0.0 && salesTax > 0.0) {
            subtotal = Money.round(total - salesTax)
        }

        // Summary reconciliation fallback if labels were detached
        if (subtotal == 0.0 || total == 0.0) {
            val resolved = resolveDetachedTotals(rawLines, decimalComma)
            if (resolved != null) {
                if (subtotal == 0.0) subtotal = resolved.subtotal
                if (salesTax == 0.0) salesTax = resolved.tax
                if (total == 0.0) total = resolved.total
            }
        }

        val itemsEndIndex = when {
            subtotalLineIndex >= 0 -> subtotalLineIndex
            totalLineIndex >= 0 -> totalLineIndex
            else -> merged.size
        }

        // ── pass 2: single-line items & sub-line quantity & discount matching ────────
        var idx = 0
        while (idx < itemsEndIndex) {
            val line = merged[idx]
            if (isPaymentOrFooterLine(line)) break
            if (!line.contains("total", ignoreCase = true) && NOISE.any { it.containsMatchIn(line) }) { idx++; continue }
            if (line.equals(vendor, ignoreCase = true)) { idx++; continue }

            // Advance Auto table line matching: [SKU] [Qty] $[UnitPrice] $[LineTotal]
            val tableMatch = TABLE_ITEM_LINE.find(line)
            if (tableMatch != null) {
                val partNum = tableMatch.groupValues[1]
                val qty = tableMatch.groupValues[2].takeIf { it.isNotEmpty() }?.toDoubleOrNull() ?: 1.0
                val unitPrice = parseMoney(tableMatch.groupValues[3], decimalComma) ?: 0.0
                val lineTotal = parseMoney(tableMatch.groupValues[4], decimalComma) ?: 0.0

                if (lineTotal > 0.0 && (qty <= 1.0 || unitPrice <= 0.0 || kotlin.math.abs(qty * unitPrice - lineTotal) <= 0.05)) {
                    // Look back up to 3 lines for description
                    var desc = partNum
                    for (back in 1..3) {
                        if (idx - back >= 0) {
                            val candidate = merged[idx - back].trim()
                            if (candidate.length in 3..70 &&
                                candidate.count { it.isLetter() } >= 3 &&
                                !isClassified(candidate) &&
                                !NOISE.any { it.containsMatchIn(candidate) } &&
                                lastMoney(candidate, decimalComma) == null
                            ) {
                                desc = candidate.replace(Regex("""\s+\d{4,7}$"""), "").trim()
                                break
                            }
                        }
                    }

                    var finalTotal = lineTotal
                    var itemDiscount = 0.0
                    var nextLineIdx = idx + 1

                    // Check if next line is discount
                    if (nextLineIdx < itemsEndIndex) {
                        val nextLine = merged[nextLineIdx].trim()
                        val nextMoney = lastMoney(nextLine, decimalComma)
                        val isNextDiscount = DISCOUNT.containsMatchIn(nextLine) ||
                            (nextMoney != null && nextMoney < 0.0) ||
                            nextLine.contains("$-") || nextLine.contains("-$")

                        if (isNextDiscount && nextMoney != null) {
                            itemDiscount = kotlin.math.abs(nextMoney)
                            discounts += itemDiscount
                            finalTotal = Money.round(lineTotal - itemDiscount)
                            nextLineIdx++
                        }
                    }

                    // Check if next line is warranty noise
                    if (nextLineIdx < itemsEndIndex && NOISE.any { it.containsMatchIn(merged[nextLineIdx]) }) {
                        nextLineIdx++
                    }

                    val costKey = CostKeyMatcher.match(desc)
                    items += ParsedItem(
                        rawText = line,
                        description = desc,
                        qty = qty,
                        unit = CostKeyMatcher.unitForKey(costKey),
                        unitPrice = if (qty > 0.0) Money.round(finalTotal / qty) else finalTotal,
                        lineTotal = finalTotal,
                        costKey = costKey,
                        discount = itemDiscount,
                        originalUnitPrice = unitPrice
                    )
                    idx = nextLineIdx
                    continue
                }
            }

            // Inline discount check (e.g. "Item $ Discount $-8.99" or "PROMO SAVINGS -5.00")
            val moneyVal = lastMoney(line, decimalComma)
            val isDiscount = DISCOUNT.containsMatchIn(line) ||
                (moneyVal != null && moneyVal < 0.0) ||
                line.contains("$-") || line.contains("-$")

            if (isDiscount && moneyVal != null) {
                val discountVal = kotlin.math.abs(moneyVal)
                if (discountVal > 0.0) {
                    discounts += discountVal
                    if (items.isNotEmpty()) {
                        val lastIdx = items.lastIndex
                        val lastItem = items[lastIdx]
                        val adjustedTotal = Money.round(lastItem.lineTotal - discountVal)
                        if (adjustedTotal > 0.0) {
                            items[lastIdx] = lastItem.copy(
                                lineTotal = adjustedTotal,
                                unitPrice = if (lastItem.qty > 0.0) Money.round(adjustedTotal / lastItem.qty) else adjustedTotal,
                                rawText = "${lastItem.rawText}\n$line",
                                discount = discountVal,
                                originalUnitPrice = if (lastItem.originalUnitPrice != null && lastItem.originalUnitPrice > 0.0) lastItem.originalUnitPrice else lastItem.unitPrice
                            )
                        }
                    }
                    idx++
                    continue // CONSUMED discount line! Do NOT add as a separate item.
                }
            }

            // Multi-quantity subline check (e.g. "2 @ 7.08" or "2 @ 10.48" or "2 0 10.48")
            if (items.isNotEmpty()) {
                val lastIndex = items.lastIndex
                val lastItem = items[lastIndex]

                val subMatch = SUBLINE_QTY_PRICE.find(line)
                var subQty: Double? = null
                var subUnitPrice: Double? = null

                if (subMatch != null) {
                    subQty = subMatch.groupValues[1].toDoubleOrNull()
                    subUnitPrice = parseMoney(subMatch.groupValues[2], decimalComma)
                } else {
                    val qtyMatch = extractQtyPriceLine(line, decimalComma)
                    if (qtyMatch != null) {
                        subQty = qtyMatch.qty
                        subUnitPrice = qtyMatch.unitPrice
                    }
                }

                if (subQty != null && subUnitPrice != null && subQty > 1.0 && subUnitPrice > 0.0) {
                    if (kotlin.math.abs(subQty * subUnitPrice - lastItem.lineTotal) < 0.05) {
                        items[lastIndex] = lastItem.copy(
                            qty = subQty,
                            unitPrice = Money.round(subUnitPrice)
                        )
                        idx++
                        continue // CONSUMED subline! Do not add as separate item.
                    }
                }
            }

            if (isClassified(line)) { idx++; continue }

            if (DIMENSIONAL.containsMatchIn(line) && lastMoney(line, decimalComma) == null) { idx++; continue }

            val item = parseItemLine(line, decimalComma)
            if (item != null) {
                // Check if next line is a description continuation (Carquest & Home Depot pattern)
                if (idx + 1 < itemsEndIndex) {
                    val nextLine = merged[idx + 1].trim()
                    val isContinuationDesc = nextLine.length in 3..70 &&
                        !isClassified(nextLine) &&
                        !NOISE.any { it.containsMatchIn(nextLine) } &&
                        lastMoney(nextLine, decimalComma) == null &&
                        SUBLINE_QTY_PRICE.find(nextLine) == null &&
                        !DISCOUNT.containsMatchIn(nextLine) &&
                        !isStrongProductLine(nextLine) &&
                        nextLine.count { it.isLetter() } >= 2

                    if (isContinuationDesc) {
                        val isPartCodeOnly = isPartNumberOrSku(item.description) ||
                            line.contains("<A>") || line.contains("<F>")
                        val finalDesc = if (isPartCodeOnly) nextLine else "${item.description} $nextLine"
                        val cleanDesc = finalDesc.replace(Regex("""^\d{5,14}\s+"""), "").trim()
                        val costKey = CostKeyMatcher.match(cleanDesc) ?: item.costKey
                        items += item.copy(
                            rawText = "${item.rawText}\n$nextLine",
                            description = cleanDesc,
                            costKey = costKey,
                            unit = CostKeyMatcher.unitForKey(costKey)
                        )
                        idx += 2
                        continue
                    }
                }
                items += item
            } else if (lastMoney(line, decimalComma) != null) {
                unresolved += line
            }
            idx++
        }

        // ── pass 2b: lines between subtotal and total (fees/core charges) ─────────
        val summaryStart = if (subtotalLineIndex >= 0) subtotalLineIndex + 1 else itemsEndIndex
        val summaryEnd = if (totalLineIndex >= 0) totalLineIndex else merged.size

        for (k in summaryStart until summaryEnd) {
            val line = merged[k]
            if (isPaymentOrFooterLine(line) || NOISE.any { it.containsMatchIn(line) }) continue
            if (SALES_TAX.containsMatchIn(line)) continue
            if (SUBTOTAL.containsMatchIn(line) || TOTAL.containsMatchIn(line) || GRAND_TOTAL.containsMatchIn(line)) continue

            val cleanLine = line.replace(MONEY, "").replace(Regex("""[:\-#*]"""), "").trim()
            val isSummaryKeyword = Regex("""\b(total|totel|totl|toial|subtotal|sub-total|tax|taxes|tender|cash|card|payment|balance|due)\b""", RegexOption.IGNORE_CASE).containsMatchIn(cleanLine)
            if (isSummaryKeyword) continue

            val feeAmount = lastMoney(line, decimalComma) ?: continue
            if (feeAmount <= 0.0) continue

            if (total > 0.0 && kotlin.math.abs(feeAmount - total) <= 0.05) continue
            if (subtotal > 0.0 && kotlin.math.abs(feeAmount - subtotal) <= 0.05) continue
            if (salesTax > 0.0 && kotlin.math.abs(feeAmount - salesTax) <= 0.05) continue

            // Determine if this fee/charge has already been accounted for in the line items
            val feeKeywords = cleanLine.split(Regex("""\s+""")).filter { it.length >= 3 && it.all { c -> c.isLetter() } }

            val itemMatchesFee = items.any { item ->
                feeKeywords.any { kw -> item.description.contains(kw, ignoreCase = true) }
            }
            val matchingItemsSum = items.filter { item ->
                feeKeywords.any { kw -> item.description.contains(kw, ignoreCase = true) }
            }.sumOf { it.lineTotal }

            val isExactSumMatch = feeKeywords.isNotEmpty() && kotlin.math.abs(matchingItemsSum - feeAmount) <= 0.05
            val currentItemsSum = items.sumOf { it.lineTotal }
            val isAlreadyInPreTaxTotal = total > 0.0 && kotlin.math.abs(currentItemsSum - (total - salesTax)) <= 0.05

            val feeAccountedFor = isExactSumMatch || (itemMatchesFee && kotlin.math.abs(matchingItemsSum - feeAmount) <= 0.05) || isAlreadyInPreTaxTotal

            if (feeAccountedFor) {
                // Fee is already accounted for in line items: do not duplicate item, but record fee amount
                if (otherFees == 0.0 || kotlin.math.abs(otherFees - feeAmount) > 0.05) {
                    otherFees += feeAmount
                }
            } else {
                // Fee was NOT accounted for in line items: add it as a line item so all charges are included
                val feeDesc = cleanLine.ifBlank { "Fee" }
                val feeItem = ParsedItem(
                    rawText = line,
                    description = feeDesc,
                    qty = 1.0,
                    unit = "EA",
                    unitPrice = feeAmount,
                    lineTotal = feeAmount
                )
                items += feeItem
                otherFees += feeAmount
            }
        }

        val cleanItems = filterInvalidItemPrices(items, subtotal, salesTax, total)
        items.clear()
        items.addAll(cleanItems)

        // ── pass 3: split-block / columnar receipt fallback ─────────────────────
        val currentSum = items.sumOf { it.lineTotal }
        val matchesSubOrFees = kotlin.math.abs(currentSum - subtotal) <= 1.0 ||
            (otherFees > 0.0 && kotlin.math.abs(currentSum - (subtotal + otherFees)) <= 1.0) ||
            (total > 0.0 && kotlin.math.abs(currentSum + salesTax - total) <= 1.0)
        val needsSplitFallback = items.isEmpty() || (subtotal > 0.0 && !matchesSubOrFees)
        if (needsSplitFallback) {
            val splitItems = parseSplitBlockItems(rawLines, items, vendor, decimalComma, subtotal, salesTax, total)
            if (splitItems.isNotEmpty()) {
                if (items.isEmpty()) {
                    items.addAll(splitItems)
                } else if (kotlin.math.abs(splitItems.sumOf { it.lineTotal } - subtotal) < 0.05) {
                    items.clear()
                    items.addAll(splitItems)
                }
                diagnostics += "Parsed ${items.size} item(s) from columnar / split-block receipt layout."
            }
        }

        // ── reconciliation ───────────────────────────────────────────────────────
        val itemSum = Money.round(items.sumOf { it.lineTotal })
        val isReconciledToSub = subtotal > 0.0 && kotlin.math.abs(itemSum - subtotal) <= 0.05
        val isReconciledWithFees = subtotal > 0.0 && otherFees > 0.0 && kotlin.math.abs(itemSum - (subtotal + otherFees)) <= 0.05
        val isReconciledToTot = total > 0.0 && kotlin.math.abs(itemSum + salesTax - total) <= 0.05

        if (isReconciledToSub || isReconciledWithFees || isReconciledToTot) {
            unresolved.clear()
        }
        val computed = Money.round(subtotal.takeIf { it > 0 } ?: itemSum + 0.0)

        if (items.isEmpty()) {
            diagnostics += "No line items recognised — the receipt may be a photo of a " +
                "different document, or the text is too blurry."
        } else if (subtotal > 0.0) {
            val gap = Money.round(itemSum - subtotal)
            if (kotlin.math.abs(gap) > 1.0 && !isReconciledWithFees && !isReconciledToTot) {
                diagnostics += "Items sum to ${Money.fmt(itemSum)} but the printed subtotal is " +
                    "${Money.fmt(subtotal)} (off by ${Money.fmt(gap)}). Some lines were probably " +
                    "missed or double-read."
            }
        } else if (itemSum > 0.0) {
            diagnostics += "No printed subtotal found — using the item sum (${Money.fmt(itemSum)})."
        }
        if (!sawTotal && computed > 0.0) {
            diagnostics += "No printed TOTAL found — computed from subtotal + salesTax + fees."
        }
        if (deposits > 0.0) diagnostics += "Separated ${Money.fmt(deposits)} of deposits from tax."
        if (discounts > 0.0) diagnostics += "Subtracted ${Money.fmt(discounts)} of discounts/credits."
        if (otherFees > 0.0) diagnostics += "Separated ${Money.fmt(otherFees)} of fees from tax."

        val initialTotal = if (total > 0.0) total else Money.round(computed + salesTax + otherFees + deposits - discounts)

        val initialParsed = ParsedReceipt(
            vendor = vendor,
            items = items,
            subtotal = if (subtotal > 0.0) subtotal else itemSum,
            salesTax = salesTax,
            otherFees = otherFees,
            deposits = deposits,
            discounts = discounts,
            total = initialTotal,
            confidence = 0.5,
            tax = salesTax,
            unresolved = unresolved.distinct(),
            rawLines = rawLines,
            diagnostics = diagnostics
        )
        return finalize(initialParsed)
    }

    fun finalize(parsed: ParsedReceipt): ParsedReceipt {
        val decimalComma = detectDecimalComma(parsed.rawLines)
        val subtotal = if (parsed.subtotal > 0.0) parsed.subtotal else parsed.items.sumOf { it.lineTotal }
        val salesTax = parsed.salesTax
        val otherFees = parsed.otherFees
        val deposits = parsed.deposits
        val discounts = parsed.discounts

        val computed = Money.round(subtotal + salesTax + otherFees + deposits - discounts)
        val effectiveTotal = if (parsed.total > 0.0) parsed.total else computed

        val cleanItems = filterInvalidItemPrices(parsed.items, subtotal, salesTax, effectiveTotal)
        val itemSum = Money.round(cleanItems.sumOf { it.lineTotal })

        val tenderRegex = Regex("""\b(cash|change|tender|payment|card|visa|mastercard|amex|discover|debit|credit|chip|swipe|approved|auth|amount)\b""", RegexOption.IGNORE_CASE)

        val isReconciled = (subtotal > 0.0 && kotlin.math.abs(itemSum - subtotal) <= 2.00) ||
            (subtotal > 0.0 && otherFees > 0.0 && kotlin.math.abs(itemSum - (subtotal + otherFees)) <= 2.00) ||
            (effectiveTotal > 0.0 && kotlin.math.abs(itemSum + salesTax - effectiveTotal) <= 2.00)

        val cleanUnresolved = if (isReconciled) {
            emptyList()
        } else {
            parsed.rawLines.filter { line ->
                val s = line.trim()
                if (s.isEmpty()) return@filter false
                if (tenderRegex.containsMatchIn(s)) return@filter false
                if (isAddressOrMetadataLine(s)) return@filter false
                if (isClassified(s)) return@filter false

                val isAlreadyParsed = cleanItems.any { item ->
                    item.rawText.contains(s, ignoreCase = true) ||
                        s.contains(item.description, ignoreCase = true) ||
                        item.description.contains(s, ignoreCase = true)
                }
                if (isAlreadyParsed) return@filter false

                val amount = lastMoney(s, decimalComma) ?: return@filter false
                val isSub = subtotal > 0.0 && kotlin.math.abs(amount - subtotal) <= 0.01
                val isTax = salesTax > 0.0 && kotlin.math.abs(amount - salesTax) <= 0.01
                val isTot = effectiveTotal > 0.0 && kotlin.math.abs(amount - effectiveTotal) <= 0.01
                val isFee = otherFees > 0.0 && kotlin.math.abs(amount - otherFees) <= 0.01

                val isItemAmount = cleanItems.any { item ->
                    kotlin.math.abs(item.lineTotal - amount) <= 0.01 ||
                        kotlin.math.abs(item.unitPrice - amount) <= 0.01
                }

                !isSub && !isTax && !isTot && !isFee && !isItemAmount
            }.distinct()
        }

        val diagnostics = mutableListOf<String>()
        if (parsed.items.isEmpty()) {
            diagnostics += "No line items recognised — the receipt may be a photo of a different document, or the text is too blurry."
        } else if (subtotal > 0.0) {
            val gapSub = Money.round(itemSum - subtotal)
            val gapFees = Money.round(itemSum - (subtotal + otherFees))
            val gapTot = if (effectiveTotal > 0.0) Money.round(itemSum + salesTax - effectiveTotal) else Double.MAX_VALUE

            if (kotlin.math.abs(gapSub) <= 0.05) {
                diagnostics += "100% Reconciled: ${parsed.items.size} item(s) sum exactly to the printed subtotal (${Money.fmt(subtotal)})."
            } else if (otherFees > 0.0 && kotlin.math.abs(gapFees) <= 0.05) {
                diagnostics += "100% Reconciled: ${parsed.items.size} item(s) sum exactly to subtotal + fees (${Money.fmt(subtotal + otherFees)})."
            } else if (effectiveTotal > 0.0 && kotlin.math.abs(gapTot) <= 0.05) {
                diagnostics += "100% Reconciled: ${parsed.items.size} item(s) sum with tax exactly to the printed total (${Money.fmt(effectiveTotal)})."
            } else {
                diagnostics += "Items sum to ${Money.fmt(itemSum)} but the printed subtotal is ${Money.fmt(subtotal)} (off by ${Money.fmt(gapSub)})."
            }
        } else if (itemSum > 0.0) {
            diagnostics += "No printed subtotal found — using the item sum (${Money.fmt(itemSum)})."
        }

        if (parsed.diagnostics.any { it.contains("Model suggestions rejected") }) {
            diagnostics += "Model suggestions rejected: did not improve subtotal match."
        }

        val confidence = when {
            parsed.items.isEmpty() -> 0.0
            isReconciled -> 0.95
            subtotal > 0.0 && kotlin.math.abs(itemSum - subtotal) < 1.0 -> 0.92
            subtotal > 0.0 && kotlin.math.abs(itemSum - subtotal) < 10.0 -> 0.7
            subtotal > 0.0 -> 0.45
            else -> 0.6
        }

        return parsed.copy(
            items = cleanItems,
            subtotal = subtotal,
            salesTax = salesTax,
            total = effectiveTotal,
            confidence = confidence,
            unresolved = cleanUnresolved,
            diagnostics = diagnostics.distinct()
        )
    }

    // ─── Helpers for Address / Metadata & Split-Block Parsing ───────────────────

    private val ADDRESS_METADATA_PATTERNS = listOf(
        Regex("""\b(blvd|boulevard|st|street|ave|avenue|rd|road|dr|drive|hwy|highway|way|pkwy|parkway|suite|ste|unit|po\s*box)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b[A-Z]{2}\s+\d{5}(-\d{4})?\b"""),
        Regex("""^\s*\d{1,5}\s+[A-Z0-9\s.,-]+(?:st|street|ave|avenue|blvd|boulevard|rd|road|dr|drive|hwy|highway)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b\d{3}[-.\s]?\d{3}[-.\s]?\d{4}\b"""),
        Regex("""\b(store|str|mgr|manager|register|terminal|cashier|transaction|trans|clerk|invoice|receipt|ref|order|acct|account|customer)\s*#?\s*\d*""", RegexOption.IGNORE_CASE),
        Regex("""\bref\s*#\s*\d+""", RegexOption.IGNORE_CASE),
        Regex("""\b(survey|feedback|visit|www\.|http|opinion|welcome)\b""", RegexOption.IGNORE_CASE)
    )

    private val SKU_ITEM_PATTERN = Regex("""^\d{5,7}\s+[A-Z0-9\s-'./()#]+$""", RegexOption.IGNORE_CASE)

    private fun isAddressOrMetadataLine(line: String): Boolean {
        val s = line.trim()
        if (s.isEmpty()) return true
        return ADDRESS_METADATA_PATTERNS.any { it.containsMatchIn(s) }
    }

    private fun isPriceTokenLine(line: String): Boolean {
        val s = line.trim()
        if (s.isEmpty()) return false
        val pattern = Regex("""^\(?-?\$?\s?\d{1,5}[.,]\d{2}\)?\s*[A-Z*T ]{0,3}$""", RegexOption.IGNORE_CASE)
        return pattern.matches(s)
    }

    private fun isDescriptionCandidate(line: String, vendor: String): Boolean {
        val s = line.trim()
        if (s.isEmpty()) return false
        if (isClassified(s)) return false
        if (NOISE.any { it.containsMatchIn(s) }) return false
        if (isAddressOrMetadataLine(s)) return false
        if (s.equals(vendor, ignoreCase = true)) return false

        val isSkuItem = SKU_ITEM_PATTERN.matches(s)
        val isValidText = s.length >= 3 && s.count { it.isLetter() } >= 2

        return isSkuItem || isValidText
    }

    // ─── Continuation-line merging ───────────────────────────────────────────

    private fun mergeContinuationLines(lines: List<String>, vendor: String = ""): List<String> {
        val out = mutableListOf<String>()
        val buffer = mutableListOf<String>()

        fun flushBuffer() {
            if (buffer.isNotEmpty()) {
                out.addAll(buffer)
                buffer.clear()
            }
        }

        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue

            val hasPrice = lastMoney(line, false) != null
            val classified = isClassified(line) ||
                NOISE.any { it.containsMatchIn(line) } ||
                isAddressOrMetadataLine(line) ||
                line.equals("SALE", ignoreCase = true)

            when {
                classified -> {
                    flushBuffer()
                    out += line
                }
                hasPrice -> {
                    val isAutoPartLine = Regex("""^(?:\d{1,2}\s+[A-Za-z0-9.]{2,5}\s+[A-Za-z0-9\-]{3,14}|CORE\s+CHARGE)""", RegexOption.IGNORE_CASE).containsMatchIn(line)
                    val isTableLine = TABLE_ITEM_LINE.find(line) != null

                    if (isAutoPartLine || isTableLine) {
                        flushBuffer()
                        out += line
                    } else if (buffer.isNotEmpty()) {
                        out += "${buffer.joinToString(" ")}  $line"
                        buffer.clear()
                    } else {
                        out += line
                    }
                }
                else -> {
                    val isNewProductHeader = isStrongProductLine(line)
                    val bufferHasProductHeader = buffer.any { isStrongProductLine(it) }

                    if ((isNewProductHeader && bufferHasProductHeader) || buffer.size >= 2) {
                        flushBuffer()
                    }

                    if (line.length in 3..70 &&
                        (line.count { it.isLetter() } >= 2 || (buffer.isNotEmpty() && line.all { it.isDigit() })) &&
                        !isAddressOrMetadataLine(line) &&
                        !line.equals("SALE", ignoreCase = true) &&
                        !NOISE.any { it.containsMatchIn(line) } &&
                        lastMoney(line, false) == null
                    ) {
                        buffer.add(line)
                    } else {
                        flushBuffer()
                        out += line
                    }
                }
            }
        }
        flushBuffer()
        return out
    }

    private fun isClassified(line: String): Boolean {
        // If line contains a 5-14 digit SKU or UPC token, it is a product item, NEVER a classified total/fee!
        if (Regex("""\b\d{5,14}\b""").containsMatchIn(line.trim())) return false
        if (line.contains("core charge", ignoreCase = true)) return false

        return SUBTOTAL.containsMatchIn(line) || TOTAL.containsMatchIn(line) ||
            SALES_TAX.containsMatchIn(line) || DEPOSIT.containsMatchIn(line) ||
            DISCOUNT.containsMatchIn(line) || RETURN.containsMatchIn(line) ||
            (OTHER_FEE.containsMatchIn(line) && !DIMENSIONAL.containsMatchIn(line) && !line.contains("free", ignoreCase = true))
    }

    private fun isPartNumberOrSku(desc: String): Boolean {
        val s = desc.trim()
        if (s.isEmpty()) return true
        if (s.all { it.isDigit() || it == '-' || it.isWhitespace() }) return true
        if (Regex("""^(?:[A-Za-z0-9]{1,5}\s+)?[A-Za-z0-9\-]{4,14}$""").matches(s)) return true
        if (Regex("""^(?:\d{1,2}\s+)?[A-Za-z0-9]{2,5}\s+[A-Za-z0-9\-]{3,14}$""").matches(s)) return true
        return false
    }

    data class QtyPriceMatch(
        val prefixDesc: String,
        val qty: Double,
        val unitPrice: Double,
        val lineTotal: Double
    )

    /**
     * Detects lines ending with `[qty][@|0|8|O|Q|a|x][unitPrice] [lineTotal]`
     * by checking the mathematical identity `qty * unitPrice == lineTotal`!
     */
    private fun extractQtyPriceLine(line: String, decimalComma: Boolean = false): QtyPriceMatch? {
        val cleaned = line.trim().trimEnd('.', ',')
        val trailing = TRAILING_MONEY.find(cleaned) ?: return null
        val lineTotal = parseMoney(trailing.groupValues[2], decimalComma) ?: return null
        if (lineTotal <= 0.0) return null
        val beforeTotal = trailing.groupValues[1].trim()

        // 1. Standard "3 @ 15.48" or "3 x 15.48" or "2 @ 14.98"
        QTY_AT_PRICE.find(beforeTotal)?.let { m ->
            val q = m.groupValues[1].toDoubleOrNull() ?: return@let
            val u = parseMoney(m.groupValues[2], decimalComma) ?: return@let
            if (q >= 1.0 && u > 0.0 && kotlin.math.abs(q * u - lineTotal) <= 0.05) {
                val desc = beforeTotal.substring(0, m.range.first).trim()
                return QtyPriceMatch(desc, q, u, lineTotal)
            }
        }

        // 2. Garbled "@" where OCR read "@" as a digit (0, 8, 6, 9, 5) or letter (O, Q, a, e)
        // e.g. "2014.98  29.96", "3045.97  137.91", "304557  137.91", "1602.58  41.28"
        val lastTokenMatch = Regex("""^(.*?)(\b\d{2,7}[.,]?\d{0,2})\s*$""").find(beforeTotal)
        if (lastTokenMatch != null) {
            val prefix = lastTokenMatch.groupValues[1].trim()
            val token = lastTokenMatch.groupValues[2].replace(',', '.')

            val dotIdx = token.indexOf('.')
            if (dotIdx >= 2) {
                val intPart = token.substring(0, dotIdx)
                val decPart = token.substring(dotIdx)

                for (qLen in 1..minOf(2, intPart.length)) {
                    val q = intPart.substring(0, qLen).toDoubleOrNull() ?: continue
                    if (q < 1.0 || q > 99.0) continue

                    // 1 garbled separator char (e.g. "2" + "0" + "14.98" -> 2 * 14.98 = 29.96)
                    if (qLen + 1 < intPart.length) {
                        val uStr = intPart.substring(qLen + 1) + decPart
                        val u = uStr.toDoubleOrNull()
                        if (u != null && u > 0.0 && kotlin.math.abs(q * u - lineTotal) <= 0.05) {
                            return QtyPriceMatch(prefix, q, u, lineTotal)
                        }
                    }
                    // 0 separator chars (e.g. "2" + "14.98")
                    if (qLen < intPart.length) {
                        val uStr = intPart.substring(qLen) + decPart
                        val u = uStr.toDoubleOrNull()
                        if (u != null && u > 0.0 && kotlin.math.abs(q * u - lineTotal) <= 0.05) {
                            return QtyPriceMatch(prefix, q, u, lineTotal)
                        }
                    }
                }
            } else if (token.length in 5..7 && token.all { it.isDigit() }) {
                // Token lost decimal point entirely, e.g. "304557" for "3 @ 45.97" -> 3 * 45.97 = 137.91!
                for (qLen in 1..minOf(2, token.length - 3)) {
                    val q = token.substring(0, qLen).toDoubleOrNull() ?: continue
                    if (q < 1.0 || q > 99.0) continue

                    if (qLen + 3 < token.length) {
                        val rest = token.substring(qLen + 1)
                        if (rest.length >= 3) {
                            val uStr = rest.substring(0, rest.length - 2) + "." + rest.takeLast(2)
                            val u = uStr.toDoubleOrNull()
                            if (u != null && u > 0.0 && kotlin.math.abs(q * u - lineTotal) <= 0.05) {
                                return QtyPriceMatch(prefix, q, u, lineTotal)
                            }
                        }
                    }
                }
            }
        }
        return null
    }

    // ─── Item line ───────────────────────────────────────────────────────────

    fun parseItemLine(line: String, decimalComma: Boolean = false): ParsedItem? {
        val cleaned = line.replace(Regex("""\s{2,}"""), "  ").trim()

        val qtyMatch = extractQtyPriceLine(cleaned, decimalComma)
        if (qtyMatch != null && qtyMatch.prefixDesc.isNotBlank()) {
            val desc = qtyMatch.prefixDesc.trim('-', ':', '.', ' ', '*')
            if (desc.length >= 2 && !desc.all { it.isDigit() || it.isWhitespace() } && !Regex("""^\d+[.,]\d+$""").matches(desc)) {
                return build(cleaned, desc, qtyMatch.qty, qtyMatch.unitPrice, qtyMatch.lineTotal)
            }
        }

        val trailing = TRAILING_MONEY.find(cleaned) ?: return null
        val price = parseMoney(trailing.groupValues[2], decimalComma) ?: return null
        val descRaw = trailing.groupValues[1].trim()
        if (descRaw.isEmpty()) return null

        // Case A: "2 @ 4.99"
        QTY_AT_PRICE.find(cleaned)?.let { m ->
            val qty = m.groupValues[1].toDoubleOrNull() ?: 1.0
            val unit = parseMoney(m.groupValues[2], decimalComma) ?: price
            val desc = cleaned.substring(0, m.range.first).trim()
            if (desc.isNotEmpty()) return build(cleaned, desc, qty, unit, price)
        }

        // Case B: leading count
        LEADING_QTY.find(descRaw)?.let { m ->
            val maybeQty = m.groupValues[1].toDoubleOrNull()
            val rest = descRaw.substring(m.range.last + 1).trim()
            if (maybeQty != null && maybeQty in 1.0..99.0 && rest.length >= 3 &&
                !DIMENSIONAL.containsMatchIn(rest) &&
                rest.first().isLetter() &&
                kotlin.math.abs(price / maybeQty * maybeQty - price) < 0.02
            ) {
                return build(cleaned, rest, maybeQty, Money.round(price / maybeQty), price)
            }
        }

        // Case C: description + price, qty 1
        val desc = descRaw.trim('-', ':', '.', ' ', '*')
        if (desc.length < 2) return null
        if (desc.all { it.isDigit() || it.isWhitespace() }) return null
        if (Regex("""^\d+[.,]\d+$""").matches(desc)) return null
        return build(cleaned, desc, 1.0, price, price)
    }

    private fun build(
        raw: String,
        desc: String,
        qty: Double,
        unitPrice: Double,
        lineTotal: Double
    ): ParsedItem {
        var rawDesc = desc.replace(Regex("""\s{2,}"""), " ").trim()

        rawDesc = rawDesc.replace(Regex("""\s+<[A-Za-z0-9\-\s]*>\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+<[AFXT]>\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+[XT]\s*$""", RegexOption.IGNORE_CASE), "")
            .trim()

        var cleanDesc = rawDesc.replace(Regex("""^(?:[A-Za-z0-9]{1,4}[- ])?\d{4}-\d{3,6}\s+"""), "")
            .replace(Regex("""^[A-Za-z0-9]{1,3}\d{6,14}\s+"""), "")
            .replace(Regex("""^\d{5,14}\s+"""), "")
            .trim()

        cleanDesc = cleanDesc.replace(Regex("""\s+\d{8,14}$"""), "")
            .replace(Regex("""\s+\d+[.,]\d+$"""), "")
            .replace(Regex("""^[A-Za-z0-9]{2,5}\s+(?=[A-Za-z0-9\-]*\d|[A-Za-z0-9]*\-)[A-Za-z0-9\-]{4,12}\s+(?=[A-Za-z])"""), "")
            .replace(Regex("""^\d{3,5}\s+(?=[A-Za-z])"""), "")
            .replace(Regex("""^[A-Za-z0-9\-]{5,14}\s+(?=[A-Za-z])"""), "")
            .replace(Regex("""\s+\d{4,7}$"""), "")
            .trim('-', ':', '*', ' ')

        val finalDesc = if (cleanDesc.length >= 2) cleanDesc else desc.trim()

        return ParsedItem(
            rawText = raw,
            description = finalDesc,
            qty = qty,
            unit = CostKeyMatcher.unitForKey(CostKeyMatcher.match(finalDesc)),
            unitPrice = Money.round(unitPrice),
            lineTotal = Money.round(lineTotal),
            costKey = CostKeyMatcher.match(finalDesc),
            negative = raw.contains('-') || raw.contains('(')
        )
    }

    private val SUBLINE_QTY_PRICE = Regex(
        """^\s*(\d{1,3})\s*(?:@|[08OQo]|©|\(c\)|a|x|X)\s*\$?\s*(\d{1,5}[.,]\s*(?:\d{2}|\d\s?[oOaAeE]|[oOaAeE]{1,2}|\d{1}))(?:\s*[A-Za-z*T0-9]{0,3})?\s*$""",
        RegexOption.IGNORE_CASE
    )

    private val SKU_LEADING_PATTERN = Regex("""^\d{5,7}\s+[A-Z0-9].*""", RegexOption.IGNORE_CASE)
    private val UPC_LEADING_PATTERN = Regex("""^\d{10,14}\s+[A-Z0-9].*""", RegexOption.IGNORE_CASE)
    private val UPC_TRAILING_PATTERN = Regex("""^[A-Z0-9][A-Z0-9\s.\-'/]{2,}?\s+\d{8,14}\b.*""", RegexOption.IGNORE_CASE)
    private val HD_HYPHEN_SKU_PATTERN = Regex("""^(?:[A-Za-z0-9]{2,6}\s+)?\d{4}-\d{3,6}\b.*""", RegexOption.IGNORE_CASE)

    private fun isStrongProductLine(line: String): Boolean {
        val s = line.trim()
        return SKU_LEADING_PATTERN.matches(s) ||
            UPC_LEADING_PATTERN.matches(s) ||
            UPC_TRAILING_PATTERN.matches(s) ||
            HD_HYPHEN_SKU_PATTERN.matches(s)
    }

    private data class TotalsTriple(val subtotal: Double, val tax: Double, val total: Double)

    private fun resolveDetachedTotals(rawLines: List<String>, decimalComma: Boolean): TotalsTriple? {
        val allPrices = rawLines.flatMap { line ->
            MONEY.findAll(line).mapNotNull { parseMoney(it.value, decimalComma) }
        }.filter { it > 0.0 }
        if (allPrices.size < 2) return null

        val counts = allPrices.groupingBy { it }.eachCount()
        val unique = allPrices.distinct()
        val maxPrice = unique.maxOrNull() ?: return null

        var bestTriple: TotalsTriple? = null
        var bestScore = -1000.0

        for (sub in unique) {
            for (tot in unique) {
                if (tot < sub) continue
                if (tot < maxPrice * 0.5) continue

                val diff = Money.round(tot - sub)
                if (diff >= 0.01 && diff <= sub * 0.15) {
                    val taxExistsOnReceipt = unique.any { kotlin.math.abs(it - diff) <= 0.01 }
                    if (!taxExistsOnReceipt) continue

                    val score = (if ((counts[tot] ?: 0) >= 2) 100.0 else 0.0) +
                        50.0 +
                        (tot / maxPrice) * 20.0
                    if (score > bestScore) {
                        bestScore = score
                        val exactTax = unique.first { kotlin.math.abs(it - diff) <= 0.01 }
                        bestTriple = TotalsTriple(sub, exactTax, tot)
                    }
                } else if (kotlin.math.abs(sub - tot) <= 0.01 && (counts[tot] ?: 0) >= 2) {
                    val score = 30.0 + (tot / maxPrice) * 20.0
                    if (score > bestScore) {
                        bestScore = score
                        bestTriple = TotalsTriple(sub, 0.0, tot)
                    }
                }
            }
        }
        return bestTriple
    }

    private fun findSubsequenceSum(
        prices: List<Double>,
        targetSum: Double,
        desiredLength: Int,
        index: Int = 0,
        currentSum: Double = 0.0,
        currentList: List<Double> = emptyList()
    ): List<Double>? {
        if (currentList.size == desiredLength) {
            return if (kotlin.math.abs(currentSum - targetSum) <= 0.05) currentList else null
        }
        if (index >= prices.size) return null
        if (prices.size - index < desiredLength - currentList.size) return null
        if (currentSum - targetSum > 0.05) return null

        val includeChoice = findSubsequenceSum(
            prices,
            targetSum,
            desiredLength,
            index + 1,
            currentSum + prices[index],
            currentList + prices[index]
        )
        if (includeChoice != null) return includeChoice

        return findSubsequenceSum(
            prices,
            targetSum,
            desiredLength,
            index + 1,
            currentSum,
            currentList
        )
    }

    private fun parseSplitBlockItems(
        rawLines: List<String>,
        alreadyParsed: List<ParsedItem>,
        vendor: String,
        decimalComma: Boolean,
        subtotal: Double = 0.0,
        salesTax: Double = 0.0,
        total: Double = 0.0
    ): List<ParsedItem> {
        val candidateLines = rawLines.filter { line ->
            val s = line.trim()
            s.isNotBlank() &&
                !isClassified(s) &&
                !NOISE.any { it.containsMatchIn(s) } &&
                !isAddressOrMetadataLine(s) &&
                !s.equals(vendor, ignoreCase = true)
        }

        if (candidateLines.isEmpty()) return emptyList()

        val rawPrices = rawLines.mapNotNull { line ->
            val s = line.trim()
            if (isPriceTokenLine(s)) parseMoney(s, decimalComma)?.takeIf { it > 0.0 } else null
        }

        val strongProductLines = rawLines.map { it.trim() }.filter { line ->
            line.isNotBlank() &&
                !isClassified(line) &&
                !NOISE.any { it.containsMatchIn(line) } &&
                !isAddressOrMetadataLine(line) &&
                isStrongProductLine(line) &&
                !isPriceTokenLine(line)
        }

        val descLines = if (strongProductLines.isNotEmpty()) {
            strongProductLines
        } else {
            candidateLines.filter { isDescriptionCandidate(it, vendor) && !isPriceTokenLine(it) && lastMoney(it, decimalComma) == null }
        }

        if (descLines.isEmpty() || rawPrices.isEmpty()) return emptyList()

        val candidateItemPrices = rawPrices.filter { p ->
            val isSub = subtotal > 0.0 && kotlin.math.abs(p - subtotal) <= 0.01
            val isTax = salesTax > 0.0 && kotlin.math.abs(p - salesTax) <= 0.01
            val isTot = total > 0.0 && kotlin.math.abs(p - total) <= 0.01
            val isOver = subtotal > 0.0 && p > subtotal + 0.01
            !isSub && !isTax && !isTot && !isOver
        }

        val matchedPrices = if (candidateItemPrices.size > descLines.size && subtotal > 0.0) {
            findSubsequenceSum(candidateItemPrices, subtotal, descLines.size) ?: candidateItemPrices
        } else {
            candidateItemPrices
        }

        if (descLines.size != matchedPrices.size) {
            return emptyList()
        }

        val sublineInfoMap = mutableMapOf<Int, Pair<Double, Double>>()
        val remainingPrices = rawPrices.toMutableList()
        matchedPrices.forEach { remainingPrices.remove(it) }

        for (j in matchedPrices.indices) {
            val p = matchedPrices[j]
            val unitMatch = remainingPrices.firstOrNull { u ->
                u < p && u > 0.0 && (2..20).any { k -> kotlin.math.abs(k * u - p) < 0.05 }
            }
            if (unitMatch != null) {
                val k = (2..20).first { k -> kotlin.math.abs(k * unitMatch - p) < 0.05 }
                sublineInfoMap[j] = (k.toDouble() to unitMatch)
                remainingPrices.remove(unitMatch)
            }
        }

        val result = mutableListOf<ParsedItem>()

        for (i in descLines.indices) {
            val d = descLines[i]
            val pr = matchedPrices[i]
            val subInfo = sublineInfoMap[i]
            val qty = subInfo?.first ?: 1.0
            val unitPrice = subInfo?.second ?: pr

            val item = buildItemFromSplit(d, pr, qty, unitPrice)
            if (item != null) result += item
        }

        return result
    }

    private fun buildItemFromSplit(
        desc: String,
        lineTotal: Double,
        qty: Double = 1.0,
        unitPrice: Double = lineTotal
    ): ParsedItem? {
        var rawDesc = desc.trim().trim('-', ':', '*', ' ')
        if (rawDesc.length < 2) return null
        if (rawDesc.all { it.isDigit() || it.isWhitespace() }) return null

        rawDesc = rawDesc.replace(Regex("""\s+<[AF]>\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+[XT]\s*$""", RegexOption.IGNORE_CASE), "")
            .trim()

        var cleanDesc = rawDesc.replace(Regex("""^\d{5,14}\s+"""), "").trim()
        cleanDesc = cleanDesc.replace(Regex("""\s+\d{8,14}$"""), "").trim()
            .trim('-', ':', '*', ' ')

        val finalDesc = if (cleanDesc.length >= 2) cleanDesc else rawDesc

        val costKey = CostKeyMatcher.match(finalDesc)
        return ParsedItem(
            rawText = "$rawDesc  ${Money.fmt(lineTotal)}",
            description = finalDesc,
            qty = qty,
            unit = CostKeyMatcher.unitForKey(costKey),
            unitPrice = Money.round(unitPrice),
            lineTotal = Money.round(lineTotal),
            costKey = costKey
        )
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    /** True when most decimals use a comma (e.g. "4,99" appears far more than "4.99"). */
    private fun detectDecimalComma(lines: List<String>): Boolean {
        var commas = 0
        var dots = 0
        lines.forEach { l ->
            commas += Regex("""\d,\d{2}\b""").findAll(l).count()
            dots += Regex("""\d\.\d{2}\b""").findAll(l).count()
        }
        return commas > dots
    }

    private fun parseMoney(token: String?, decimalComma: Boolean): Double? {
        if (token == null) return null
        var t = token.trim()
            .replace(Regex("""[.,]\s*[oOaAeE]{1,2}$""")) { "." + "0".repeat(it.value.trim().filter { c -> c.isLetter() }.length.coerceIn(1, 2)) }
            .replace(Regex("""[.,]\s*(\d)[oOaAeE]$""")) { "." + it.groupValues[1] + "0" }
            .replace(Regex("""[^\d.,\-()]"""), "")
        val negative = t.startsWith("-") || (t.startsWith("(") && t.endsWith(")"))
        t = t.replace("(", "").replace(")", "").replace("-", "")
        if (t.isEmpty()) return null
        val normalised = if (decimalComma) t.replace(".", "").replace(",", ".") else t.replace(",", ".")
        val v = normalised.toDoubleOrNull() ?: return null
        return if (negative) -v else v
    }

    private fun lastMoney(s: String, decimalComma: Boolean): Double? {
        val m = MONEY.findAll(s).lastOrNull() ?: return null
        return parseMoney(m.value, decimalComma)
    }

    private fun detectVendor(lines: List<String>): String {
        val phoneRegex = Regex("""\d{3}[-.\s]?\d{3}[-.\s]?\d{4}""")
        val headerLines = lines.take(12)

        for (line in headerLines) {
            val lower = line.lowercase()
            if (lower.contains("lowe's") || lower.contains("lowes") || lower.contains("lowe s") || lower.contains("lowes.com")) {
                return "Lowe's"
            }
            if (lower.contains("home depot") || lower.contains("homedepot") || lower.contains("how doers") || lower.contains("get more done")) {
                return "The Home Depot"
            }
            if (lower.contains("harbor freight")) {
                return "Harbor Freight"
            }
            if (lower.contains("menards")) {
                return "Menards"
            }
            if (lower.contains("advance auto")) {
                return "Advance Auto Parts"
            }
            if (lower.contains("carquest") || lower.contains("car quest")) {
                return "Carquest"
            }
        }

        for (line in headerLines) {
            val lower = line.lowercase()
            if (phoneRegex.containsMatchIn(line)) continue
            if (lastMoney(line, false) != null) continue

            val hit = KNOWN_VENDORS.firstOrNull { lower.contains(it) }
            if (hit != null) return line.take(48).trim()

            if (line.length in 3..40 &&
                line.count { it.isLetter() } > line.length / 2 &&
                !line.contains("receipt", true) &&
                !line.contains("invoice", true) &&
                !line.contains("welcome", true) &&
                !NOISE.any { it.containsMatchIn(line) }
            ) {
                return line.trim()
            }
        }
        return ""
    }
}

/**
 * Maps receipt abbreviations onto canonical cost-book keys.
 *
 * Order matters — first match wins, so put specific rules before generic ones
 * ("joist hanger" before "hanger", "2x8" before "stud").
 */
object CostKeyMatcher {

    data class Rule(val pattern: Regex, val key: String)

    val rules: List<Rule> = listOf(
        // ── lumber: dimensional patterns first, they're the most specific ──
        Rule(Regex("""2\s*[xX×]\s*4\s*[xX×]\s*(8|10|12|14|16)"""), "lumber.2x4.dimensional"),
        Rule(Regex("""2\s*[xX×]\s*6\s*[xX×]\s*(8|10|12|14|16)"""), "lumber.2x6.dimensional"),
        Rule(Regex("""2\s*[xX×]\s*8\s*[xX×]\s*(8|10|12|14|16)"""), "lumber.2x8.dimensional"),
        Rule(Regex("""2\s*[xX×]\s*10\s*[xX×]"""), "lumber.2x10.dimensional"),
        Rule(Regex("""2\s*[xX×]\s*12\s*[xX×]"""), "lumber.2x12.dimensional"),
        Rule(Regex("""4\s*[xX×]\s*4\s*[xX×]"""), "lumber.4x4.post"),
        Rule(Regex("""6\s*[xX×]\s*6\s*[xX×]"""), "lumber.6x6.post"),
        Rule(Regex("""\b\d/\d{1,2}\s*(ply|plywood|sheath)|\bplywood\b""", RegexOption.IGNORE_CASE), "sheet.goods.plywood"),
        Rule(Regex("""\bosb\b|\bstrand\s*board|\bsheathing""", RegexOption.IGNORE_CASE), "sheet.goods.osb"),
        Rule(Regex("""\bmudsill|\bmud\s*sill|\b(sill|mud\s*sill|sole|top|bottom|treated)\s*plate\b""", RegexOption.IGNORE_CASE), "lumber.plate"),
        Rule(Regex("""\bstud""", RegexOption.IGNORE_CASE), "lumber.stud"),
        Rule(Regex("""\bjoist""", RegexOption.IGNORE_CASE), "lumber.joist"),
        Rule(Regex("""\brafter""", RegexOption.IGNORE_CASE), "lumber.rafter"),
        Rule(Regex("""\bheader|\blvl\b|\bmicrolam""", RegexOption.IGNORE_CASE), "lumber.header"),
        Rule(Regex("""\bdeck\s*board|\b5/4|\bdecking""", RegexOption.IGNORE_CASE), "lumber.decking"),
        Rule(Regex("""\bbaluster|\brailing|\bhandrail""", RegexOption.IGNORE_CASE), "lumber.railing"),

        // ── hardware / connectors BEFORE generic fastener rules ──
        Rule(Regex("""\bjoist\s*hanger|\bjoist\s*hnge""", RegexOption.IGNORE_CASE), "hardware.joist_hanger"),
        Rule(Regex("""\bhurricane\s*tie|\brafter\s*tie""", RegexOption.IGNORE_CASE), "hardware.hurricane_tie"),
        Rule(Regex("""\bpost\s*(cap|base|anchor)|\bsimpson\s*aba""", RegexOption.IGNORE_CASE), "hardware.post_base"),
        Rule(Regex("""\bledger\s*lock|\blag\s*screw|\bcarriage\s*bolt""", RegexOption.IGNORE_CASE), "hardware.ledger_fastener"),
        Rule(Regex("""\bsimpson|\bstrong\s*tie|\busp\b""", RegexOption.IGNORE_CASE), "hardware.connector"),

        // ── drywall ──
        Rule(Regex("""\bdrywall|\bsheetrock|\bgypsum|\br/o\b""", RegexOption.IGNORE_CASE), "drywall.sheet"),
        Rule(Regex("""\bjoint\s*compound|\bmud\b|\btopping""", RegexOption.IGNORE_CASE), "drywall.compound"),
        Rule(Regex("""\bdrywall\s*tape|\bmesh\s*tape|\bpaper\s*tape""", RegexOption.IGNORE_CASE), "drywall.tape"),
        Rule(Regex("""\bcorner\s*bead""", RegexOption.IGNORE_CASE), "drywall.corner_bead"),

        // ── insulation ──
        Rule(Regex("""\binsulat|\br-?\s?1[15]\b|\br-?\s?2[01]\b|\bbatt""", RegexOption.IGNORE_CASE), "insulation.batt"),
        Rule(Regex("""\bspray\s*foam|\bclosed\s*cell|\bopen\s*cell""", RegexOption.IGNORE_CASE), "insulation.spray_foam"),

        // ── fasteners ──
        Rule(Regex("""\bdeck\s*screw|\bconstruction\s*screw|\bstructural\s*screw|\bgrk\b|\bsdws""", RegexOption.IGNORE_CASE), "fastener.structural_screw"),
        Rule(Regex("""\bscrew""", RegexOption.IGNORE_CASE), "fastener.screw"),
        Rule(Regex("""\bcommon\s*nail|\bframing\s*nail|\bnail""", RegexOption.IGNORE_CASE), "fastener.nail"),
        Rule(Regex("""\banchor|\bwedge|\bsleeve\s*anchor""", RegexOption.IGNORE_CASE), "hardware.anchor"),

        // ── concrete ──
        Rule(Regex("""\bquikrete|\bsakrete|\bconcrete\s*mix|\bportland""", RegexOption.IGNORE_CASE), "concrete.bag"),
        Rule(Regex("""\brebar|\bre-?bar|\bmesh\b""", RegexOption.IGNORE_CASE), "concrete.rebar"),

        // ── electrical ──
        Rule(Regex("""\bromex|\bnm-?b\b|\b1[24]/?2\b|\b1[24]-2\b""", RegexOption.IGNORE_CASE), "electrical.romex"),
        Rule(Regex("""\breceptacle|\boutlet""", RegexOption.IGNORE_CASE), "electrical.receptacle"),
        Rule(Regex("""\b3-?way\s*switch|\bswitch""", RegexOption.IGNORE_CASE), "electrical.switch"),
        Rule(Regex("""\bgfci|\bafci|\bbreaker|\bbr\b\s*\d+""", RegexOption.IGNORE_CASE), "electrical.breaker"),
        Rule(Regex("""\bwire\s*nut|\bwirenut|\bwago""", RegexOption.IGNORE_CASE), "electrical.wire_nut"),
        Rule(Regex("""\bromex\s*staple|\bstaple""", RegexOption.IGNORE_CASE), "electrical.staple"),

        // ── plumbing ──
        Rule(Regex("""\bpex\b|\bsharkbite|\bpush\s*fit""", RegexOption.IGNORE_CASE), "plumbing.pex"),
        Rule(Regex("""\bpvc\b|\babs\b|\bsch\s*40""", RegexOption.IGNORE_CASE), "plumbing.pvc"),
        Rule(Regex("""\bcopper\b|\btype\s*l\b""", RegexOption.IGNORE_CASE), "plumbing.copper"),
        Rule(Regex("""\bvalve|\bball\s*cock""", RegexOption.IGNORE_CASE), "plumbing.valve"),
        Rule(Regex("""\belbow|\btee\b|\bcoupling|\bunion""", RegexOption.IGNORE_CASE), "plumbing.fitting"),
        Rule(Regex("""\bteflon|\bpipe\s*dope|\bthread\s*seal""", RegexOption.IGNORE_CASE), "plumbing.sealant"),

        // ── envelope / roofing ──
        Rule(Regex("""\btyvek|\btypar|\bhouse\s*wrap|\bweather\s*barrier""", RegexOption.IGNORE_CASE), "envelope.housewrap"),
        Rule(Regex("""\bflashing|\bdrip\s*edge|\bdrip\s*cap""", RegexOption.IGNORE_CASE), "roofing.flashing"),
        Rule(Regex("""\bice\s*(dam|&)\s*(water|shield)|\bgrace\b|\bunderlayment""", RegexOption.IGNORE_CASE), "roofing.underlayment"),
        Rule(Regex("""\bshingle""", RegexOption.IGNORE_CASE), "roofing.shingle"),
        Rule(Regex("""\bridge\s*vent|\bvent\s*strip""", RegexOption.IGNORE_CASE), "roofing.ridge_vent"),
        Rule(Regex("""\bsiding|\blap\s*siding|\bclapboard""", RegexOption.IGNORE_CASE), "siding.lap"),
        Rule(Regex("""\bhardie|\bfiber\s*cement""", RegexOption.IGNORE_CASE), "siding.fiber_cement"),

        // ── finishes ──
        Rule(Regex("""\bprimer|\bbonding""", RegexOption.IGNORE_CASE), "paint.primer"),
        Rule(Regex("""\bpaint|\blatex|\benamel|\bacrylic""", RegexOption.IGNORE_CASE), "paint.interior"),
        Rule(Regex("""\bcaulk|\bsealant|\bsilicone|\bwindow\s*seal""", RegexOption.IGNORE_CASE), "finish.caulk"),
        Rule(Regex("""\bthinset|\bgrout\b|\btile\b""", RegexOption.IGNORE_CASE), "finish.tile"),
        Rule(Regex("""\blvp\b|\bvinyl\s*plank|\blaminate|\bhardwood|\bengineered\s*floor""", RegexOption.IGNORE_CASE), "finish.flooring"),
        Rule(Regex("""\bbaseboard|\bcasing|\btrim\b|\bmoulding|\bmolding|\bcrown""", RegexOption.IGNORE_CASE), "finish.trim"),

        // ── consumables ──
        Rule(Regex("""\bblade|\bbit\b|\bdisk|\bdisc\b|\bsanding|\bsandpaper""", RegexOption.IGNORE_CASE), "consumable.tooling"),
        Rule(Regex("""\bglove|\bmask|\brespirator|\bsafety|\bglasses|\bear\s*plug""", RegexOption.IGNORE_CASE), "consumable.ppe"),
        Rule(Regex("""\bcaulk\s*gun|\btape\s*measure|\bchalk""", RegexOption.IGNORE_CASE), "consumable.tool"),
        Rule(Regex("""\bdumpster|\bhaul|\bbagster""", RegexOption.IGNORE_CASE), "site.disposal")
    )

    fun match(description: String): String? =
        rules.firstOrNull { it.pattern.containsMatchIn(description) }?.key

    fun unitForKey(key: String?): String = when {
        key == null -> "EA"
        key.startsWith("lumber.") -> "LF"
        key.startsWith("sheet.") -> "SHT"
        key.startsWith("drywall.sheet") -> "SHT"
        key.startsWith("concrete.bag") -> "BAG"
        key.startsWith("insulation.") || key.startsWith("siding.") -> "SF"
        key.startsWith("fastener.") -> "BOX"
        key.startsWith("paint.") -> "GAL"
        key.startsWith("plumbing.pex") || key.startsWith("plumbing.copper") -> "LF"
        key.startsWith("electrical.romex") -> "LF"
        key.startsWith("roofing.shingle") -> "BNDL"
        key.startsWith("hardware.connector") -> "EA"
        else -> "EA"
    }
}