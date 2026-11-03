package com.dmgallery.campfire.estimator

data class ExpandedLine(
    val description: String,
    val trade: String,
    val qty: Double,
    val unit: String,
    val modelPrice: Double?,
    val isLabor: Boolean
)

object LineExpander {

    private fun normalizeUnit(raw: String): String? {
        val u = raw.lowercase().trim().replace(" ", "").replace(".", "")
        return when (u) {
            "ea", "each" -> "ea"
            "ft", "foot", "feet" -> "ft"
            "lf", "linearft", "linearfeet" -> "lf"
            "sqft", "sf", "squarefeet", "squareft" -> "sqft"
            "sheet", "sheets" -> "sheet"
            "box", "boxes" -> "box"
            "lot", "lots" -> "lot"
            "hrs", "hr", "hour", "hours" -> "HRS"
            else -> null
        }
    }

    fun parse(raw: String): List<ExpandedLine> = parse(raw, "")

    fun parse(raw: String, trade: String): List<ExpandedLine> {
        val out = mutableListOf<ExpandedLine>()
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        val lineRegex = Regex("""(?im)^[-*]?\s*(?:\*\*)?LINE:\s*(?:\*\*)?\s*(.*)""")
        val matches = lineRegex.findAll(text).toList()
        if (matches.isEmpty()) return emptyList()

        for (i in matches.indices) {
            val match = matches[i]
            val desc = match.groupValues[1].trim().removeSurrounding("**").trim()
            val startIdx = match.range.last + 1
            val endIdx = if (i + 1 < matches.size) matches[i + 1].range.first else text.length
            val blockContent = text.substring(startIdx, endIdx)

            var qty: Double? = null
            var unitStr: String? = null
            var priceStr: String? = null

            for (rawLine in blockContent.lines()) {
                val line = rawLine.trim()
                val qtyMatch = Regex("""(?i)^[-*]?\s*(?:\*\*)?Qty:\s*(?:\*\*)?\s*(.*)""").find(line)
                if (qtyMatch != null) {
                    val qVal = qtyMatch.groupValues[1].trim().removeSurrounding("**").trim()
                    qty = Regex("""-?\d+(?:\.\d+)?""").find(qVal)?.value?.toDoubleOrNull()
                    continue
                }
                val unitMatch = Regex("""(?i)^[-*]?\s*(?:\*\*)?Unit:\s*(?:\*\*)?\s*(.*)""").find(line)
                if (unitMatch != null) {
                    unitStr = unitMatch.groupValues[1].trim().removeSurrounding("**").trim()
                    continue
                }
                val priceMatch = Regex("""(?i)^[-*]?\s*(?:\*\*)?Price:\s*(?:\*\*)?\s*(.*)""").find(line)
                if (priceMatch != null) {
                    priceStr = priceMatch.groupValues[1].trim().removeSurrounding("**").trim()
                    continue
                }
            }

            if (desc.isBlank()) continue
            if (qty == null || qty <= 0.0 || qty > 2000.0) continue
            if (unitStr == null) continue

            val normalizedUnit = normalizeUnit(unitStr) ?: continue

            val isLabor = normalizedUnit.equals("HRS", ignoreCase = true) ||
                (priceStr != null && priceStr.trim().equals("labor", ignoreCase = true))

            val finalUnit = if (isLabor) "HRS" else normalizedUnit

            var invalidPrice = false
            val modelPrice: Double? = if (isLabor) {
                null
            } else {
                if (priceStr == null || priceStr.trim().equals("unknown", ignoreCase = true)) {
                    null
                } else {
                    val cleaned = priceStr.replace("$", "").trim()
                    val p = Regex("""-?\d+(?:\.\d+)?""").find(cleaned)?.value?.toDoubleOrNull()
                    if (p != null && (p < 0.0 || p > 5000.0)) {
                        invalidPrice = true
                        null
                    } else {
                        p
                    }
                }
            }

            if (invalidPrice) continue

            out.add(
                ExpandedLine(
                    description = desc,
                    trade = trade,
                    qty = qty,
                    unit = finalUnit,
                    modelPrice = modelPrice,
                    isLabor = isLabor
                )
            )
        }
        return out
    }

    suspend fun expand(
        item: WorkItem,
        spec: JobSpec,
        brief: String,
        session: LlmSession,
        onGenerated: (suspend (raw: String, durationMs: Long, error: String) -> Unit)? = null
    ): List<ExpandedLine> {
        if (item.action == WorkAction.KEEP) return emptyList()

        val tradeStr = if (item.trade.isNotBlank()) item.trade else "construction"
        val system = """You are a licensed $tradeStr contractor listing every MATERIAL and every LABOR task needed for ONE work item on a residential job. Be complete: include fittings, fasteners, connectors, sealants, boxes, cover plates, consumables, and rough-in AND finish labor. If Supplier is client, the main client-supplied unit has Price: 0 and the description ends with '(client supplied)', but still list installation hardware and labor. Output only blocks in exactly this form:
LINE: <description with size/spec>
Qty: <number>
Unit: <ea, ft, lf, sqft, sheet, box, lot, or HRS>
Price: <US dollars per unit for materials, or unknown. For labor lines write the word labor>
Example for 'relocate shower drain 18 inches':
LINE: 2 in. PVC DWV pipe, 10 ft stick
Qty: 2
Unit: ea
Price: 9.50
LINE: 2 in. PVC P-trap
Qty: 1
Unit: ea
Price: 6.75
LINE: 2 in. PVC fittings (elbows, couplings, tees)
Qty: 1
Unit: lot
Price: 18.00
LINE: PVC primer and solvent cement
Qty: 1
Unit: ea
Price: 14.00
LINE: Pipe hangers and straps
Qty: 1
Unit: lot
Price: 8.00
LINE: Drain relocation rough-in labor
Qty: 6
Unit: HRS
Price: labor"""

        val otherItems = spec.items.filter { it.key != item.key }.map { it.label }
        val userPrompt1 = buildString {
            appendLine("BRIEF: ${brief.take(700)}")
            appendLine("ITEM: ${item.label}")
            appendLine("TRADE: ${item.trade}")
            appendLine("ACTION: ${item.action?.name ?: "UNKNOWN"}")
            appendLine("SUPPLIER: ${item.supplier.name}")
            appendLine("QTY/UNIT: ${item.qty ?: "unknown"} ${item.unit}")
            appendLine("LOCATION: ${item.location.ifBlank { "unknown" }}")
            appendLine("DETAILS: ${item.details.ifBlank { "none" }}")
            appendLine("OTHER ITEMS IN THIS JOB: ${otherItems.joinToString(", ").ifBlank { "none" }}")
            if (item.action == WorkAction.REMOVE) {
                appendLine("NOTE: Action is REMOVE. Output ONLY demolition/removal LABOR lines (Price: labor, Unit: HRS). Do not list any material lines.")
            }
        }

        val start1 = System.currentTimeMillis()
        val reply1 = try {
            val r = session.generate(
                system = system,
                user = userPrompt1,
                maxTokens = 900,
                temperature = 0.3,
                thinking = false
            )
            val dur = System.currentTimeMillis() - start1
            onGenerated?.invoke(r, dur, "")
            r
        } catch (t: Throwable) {
            val dur = System.currentTimeMillis() - start1
            onGenerated?.invoke("", dur, t.message ?: "generation error")
            ""
        }

        val parsed1 = parse(reply1, item.trade)
        if (parsed1.isNotEmpty()) {
            return parsed1
        }

        val userPrompt2 = "$userPrompt1\n\nYour previous reply could not be parsed. Output ONLY LINE blocks in the exact format specified."
        val start2 = System.currentTimeMillis()
        val reply2 = try {
            val r = session.generate(
                system = system,
                user = userPrompt2,
                maxTokens = 900,
                temperature = 0.3,
                thinking = false
            )
            val dur = System.currentTimeMillis() - start2
            onGenerated?.invoke(r, dur, "")
            r
        } catch (t: Throwable) {
            val dur = System.currentTimeMillis() - start2
            onGenerated?.invoke("", dur, t.message ?: "generation error")
            ""
        }

        return parse(reply2, item.trade)
    }
}
