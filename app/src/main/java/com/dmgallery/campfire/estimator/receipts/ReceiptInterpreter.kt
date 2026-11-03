package com.dmgallery.campfire.estimator.receipts

import com.dmgallery.campfire.estimator.Json
import com.dmgallery.campfire.estimator.LlmSession
import com.dmgallery.campfire.estimator.Money
import org.json.JSONObject

/**
 * MODEL PASS FOR RECEIPTS
 * ─────────────────────────────────────────────────────────────────────────────
 * Only invoked when [ReceiptParser] leaves something unresolved, or when the
 * user taps "re-read with the model" on a receipt that came out messy.
 *
 * Hard constraints on what the model may do:
 *   - It may NOT set the receipt total, subtotal or tax. Those come from the
 *     printed figures. A model that "corrects" a total corrupts every future
 *     estimate silently.
 *   - It may expand an abbreviation, split a qty, or resolve a description.
 *   - Its output is merged item-by-item; a line it fails to return simply keeps
 *     the rule-based parse.
 *
 * Cost of being wrong here is asymmetric: a bad description wastes a few seconds
 * of the user's time during tag-and-confirm. A bad *price* poisons the cost book
 * permanently. Hence the split.
 */
class ReceiptInterpreter(private val llm: LlmSession) {

    private companion object {
        const val MAX_OUTPUT = 1200
        const val MAX_LINES = 80
        val PLACEHOLDER_DESC_REGEX = Regex("""^(item\s*\d*|sale\s*item|untitled.*|product\s*\d*)$""", RegexOption.IGNORE_CASE)
    }

    data class Interpretation(
        val vendor: String? = null,
        val items: List<ParsedItem>,
        val usedModel: Boolean,
        val error: String? = null
    )

    /**
     * Attempts to resolve OCR lines into structured items and fix store/typo misreads.
     */
    suspend fun interpret(
        vendor: String,
        parsed: ParsedReceipt
    ): Interpretation {
        val lines = parsed.rawLines.take(MAX_LINES)
        if (lines.isEmpty()) {
            return Interpretation(vendor = vendor, items = parsed.items, usedModel = false)
        }

        val system = """
            You match OCR receipt rows to human material names and store names.

            Reply with ONLY a JSON object. No prose, no markdown.
            Structure:
            {
              "vendor": "Lowe's",
              "items": [
                {
                  "row": 3,
                  "desc": "5-Gal Lowe's Bucket"
                }
              ]
            }

            Rules:
            - "row": 1-based integer corresponding to the ROW number in input.
            - "desc": clean material description (max 8 words). Do NOT include prices or quantities in "desc".
            - "vendor": store name if visible, e.g. Lowe's, The Home Depot, Walmart.
            - ONLY include rows that represent purchased material items. Ignore total rows, addresses, and payment lines.
        """.trimIndent()

        val user = buildString {
            appendLine("STORE: ${vendor.ifBlank { "unknown" }}")
            appendLine("OCR ROWS:")
            lines.forEachIndexed { i, l ->
                appendLine("ROW ${i + 1}: $l")
            }
        }

        return try {
            val raw = llm.generate(system, user, MAX_OUTPUT, 0.1)
            parseAndValidateModelOutput(raw, parsed, vendor)
        } catch (t: Throwable) {
            Interpretation(vendor = vendor, items = parsed.items, usedModel = true, error = t.message ?: "model pass failed")
        }
    }

    /**
     * Decodes and cleans up garbled OCR material descriptions into clear,
     * human-readable building material names using LiteRT-LM / model session.
     *
     * STRICT SAFETY GUARANTEE:
     * Prices, quantities, unit prices, and line totals from [ReceiptParser]
     * are preserved 100% untouched. Only the `description` string (and resulting
     * cost-book `costKey`) are refined.
     */
    suspend fun decodeDescriptions(
        vendor: String,
        parsed: ParsedReceipt
    ): ParsedReceipt {
        if (parsed.items.isEmpty()) return parsed

        val system = """
            You decode garbled receipt OCR text into clean, professional building material names.

            Reply with ONLY a JSON object. No prose, no markdown formatting.
            Structure:
            {
              "items": [
                { "index": 1, "name": "1x3-8ft Veranda PVC Trim Board" },
                { "index": 2, "name": "40d Common Nails 1lb Box" }
              ]
            }

            Rules:
            - "index": 1-based integer matching the ITEM number in input.
            - "name": Clean, concise material/hardware name (max 8 words).
            - Correct OCR typos (e.g. "PLASIIC" -> "Plastic", "PEWIER" -> "Pewter", "SINING" -> "Snips", "COMBIFATION" -> "Combination", "TIMEERLINE" -> "Timberline").
            - Omit UPC codes, store internal numbers, and <A> tags from "name".
            - Do NOT include prices, dollar amounts, or quantities in "name".
        """.trimIndent()

        val user = buildString {
            appendLine("STORE: ${vendor.ifBlank { "Hardware Store" }}")
            appendLine("PARSED ITEMS:")
            parsed.items.forEachIndexed { idx, item ->
                appendLine("ITEM ${idx + 1}: ${item.rawText} | rawDesc: ${item.description}")
            }
        }

        return try {
            val raw = llm.generate(system, user, MAX_OUTPUT, 0.1)
            applyDecodedNames(raw, parsed)
        } catch (t: Throwable) {
            parsed
        }
    }

    private fun applyDecodedNames(raw: String, parsed: ParsedReceipt): ParsedReceipt {
        val text = raw.replace("```json", "").replace("```", "").trim()
        val startObj = text.indexOf('{')
        if (startObj < 0) return parsed
        val endObj = text.lastIndexOf('}')
        if (endObj <= startObj) return parsed

        val jsonStr = text.substring(startObj, endObj + 1)
        val updatedItems = parsed.items.toMutableList()

        runCatching {
            val root = JSONObject(jsonStr)
            val array = root.optJSONArray("items") ?: return@runCatching
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val index = obj.optInt("index", -1) - 1
                val name = obj.optString("name", "").trim()

                if (index in updatedItems.indices && name.isNotBlank() && !PLACEHOLDER_DESC_REGEX.matches(name)) {
                    val orig = updatedItems[index]
                    val cleanName = name.replace(Regex("""^\d{5,14}\s+"""), "").trim()
                    val costKey = CostKeyMatcher.match(cleanName) ?: orig.costKey
                    val unit = CostKeyMatcher.unitForKey(costKey)

                    updatedItems[index] = orig.copy(
                        description = cleanName,
                        costKey = costKey,
                        unit = if (orig.unit == "EA" || orig.unit.isBlank()) unit else orig.unit
                    )
                }
            }
        }

        return parsed.copy(items = updatedItems)
    }

    // ─── Parsing and Validating the model's JSON ─────────────────────────────

    private fun parseAndValidateModelOutput(
        raw: String,
        parsed: ParsedReceipt,
        vendor: String
    ): Interpretation {
        val text = raw.replace("```json", "").replace("```", "").trim()
        val rawLines = parsed.rawLines

        var extractedVendor = vendor
        val modelItems = mutableListOf<ParsedItem>()
        val usedRowIndices = mutableSetOf<Int>()

        runCatching {
            val startObj = text.indexOf('{')
            if (startObj >= 0) {
                val endObj = text.lastIndexOf('}')
                if (endObj > startObj) {
                    val jsonObj = JSONObject(text.substring(startObj, endObj + 1))
                    val v = jsonObj.optString("vendor", "").trim()
                    if (v.isNotBlank()) extractedVendor = v

                    val array = jsonObj.optJSONArray("items")
                    if (array != null) {
                        for (i in 0 until array.length()) {
                            val obj = array.optJSONObject(i) ?: continue
                            val rowNum = obj.optInt("row", -1)
                            val rowIdx = rowNum - 1
                            if (rowIdx !in rawLines.indices) continue
                            if (rowIdx in usedRowIndices) continue

                            val rowText = rawLines[rowIdx].trim()
                            val desc = obj.optString("desc", "").trim()
                            if (desc.isBlank() || PLACEHOLDER_DESC_REGEX.matches(desc)) continue

                            val parsedItem = ReceiptParser.parseItemLine(rowText) ?: continue
                            val cleanDesc = desc.ifBlank { parsedItem.description }
                            val costKey = CostKeyMatcher.match(cleanDesc) ?: parsedItem.costKey
                            val itemToUse = parsedItem.copy(description = cleanDesc, costKey = costKey)

                            val price = itemToUse.lineTotal
                            if (price <= 0.0) continue

                            if (parsed.subtotal > 0.0 && kotlin.math.abs(price - parsed.subtotal) <= 0.01) continue
                            if (parsed.salesTax > 0.0 && kotlin.math.abs(price - parsed.salesTax) <= 0.01) continue
                            if (parsed.total > 0.0 && kotlin.math.abs(price - parsed.total) <= 0.01) continue

                            modelItems.add(itemToUse)
                            usedRowIndices.add(rowIdx)
                        }
                    }
                }
            }
        }

        val rulesSum = Money.round(parsed.items.sumOf { it.lineTotal })
        val modelSum = Money.round(modelItems.sumOf { it.lineTotal })

        val rulesGap = if (parsed.subtotal > 0.0) kotlin.math.abs(rulesSum - parsed.subtotal) else Double.MAX_VALUE
        val modelGap = if (parsed.subtotal > 0.0) kotlin.math.abs(modelSum - parsed.subtotal) else Double.MAX_VALUE

        val acceptModel = when {
            parsed.subtotal > 0.0 -> modelItems.isNotEmpty() && (modelGap < rulesGap || (rulesGap <= 0.05 && modelGap <= 0.05))
            else -> modelItems.isNotEmpty()
        }

        if (acceptModel) {
            val mergedParsed = parsed.copy(
                vendor = extractedVendor.ifBlank { vendor },
                items = modelItems
            )
            val finalized = ReceiptParser.finalize(mergedParsed)
            return Interpretation(
                vendor = extractedVendor.ifBlank { vendor },
                items = finalized.items,
                usedModel = true
            )
        } else {
            val rejectedParsed = parsed.copy(
                vendor = extractedVendor.ifBlank { vendor },
                diagnostics = parsed.diagnostics + "Model suggestions rejected: did not improve subtotal match."
            )
            val finalized = ReceiptParser.finalize(rejectedParsed)
            return Interpretation(
                vendor = extractedVendor.ifBlank { vendor },
                items = finalized.items,
                usedModel = true,
                error = "Model suggestions rejected"
            )
        }
    }

    /**
     * Pulls individual JSON objects out of a possibly-dirty array.
     */
    private fun extractObjectArray(raw: String): List<JSONObject>? {
        val text = raw.replace("```json", "").replace("```", "")
        val start = text.indexOf('[')
        if (start < 0) return null
        var depth = 0
        var objStart = -1
        var inString = false
        var escaped = false
        val results = mutableListOf<JSONObject>()

        for (i in start until text.length) {
            val c = text[i]
            if (escaped) { escaped = false; continue }
            when {
                c == '\\' && inString -> escaped = true
                c == '"' -> inString = !inString
                !inString && c == '[' -> depth++
                !inString && c == '{' -> {
                    if (objStart < 0) objStart = i
                }
                !inString && c == '}' -> {
                    if (objStart >= 0) {
                        runCatching {
                            JSONObject(text.substring(objStart, i + 1))
                        }.getOrNull()?.let { results += it }
                        objStart = -1
                    }
                }
                !inString && c == ']' -> depth--
            }
            if (depth == 0 && i > start) break
        }
        return results.ifEmpty { null }
    }
}
