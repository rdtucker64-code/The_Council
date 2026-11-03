package com.dmgallery.campfire.estimator

object CompletenessPass {

    const val SYSTEM = "You review ONE trade's lines on a construction estimate for omissions. You get the work items, the lines already priced, and a checklist. Add a LINE block only for something clearly required that is missing. Maximum 6. Do not repeat anything already listed. If nothing is missing output exactly NONE. Use the same LINE format (Qty/Unit/Price)."

    suspend fun run(
        trade: String,
        spec: JobSpec,
        brief: String,
        currentLines: List<CalcLine>,
        session: LlmSession
    ): List<ExpandedLine> {
        val checklist = TradeChecklists.items[trade]?.joinToString(", ") ?: "standard materials, fittings, fasteners, and labor"

        val relevantItems = spec.items.filter {
            it.trade.equals(trade, ignoreCase = true) || DeterministicScope.phaseForWord(it.trade) == trade
        }.ifEmpty { spec.items }

        val linesInTrade = currentLines.filter { it.phase.equals(trade, ignoreCase = true) }

        val userPrompt = buildString {
            appendLine("TRADE BEING REVIEWED: $trade (${Phases.display(trade)})")
            appendLine("PROJECT BRIEF: ${brief.take(700)}")
            appendLine()
            appendLine("TRADE CHECKLIST (check if any of these are missing but needed):")
            appendLine(checklist)
            appendLine()
            appendLine("WORK ITEMS FOR THIS TRADE:")
            if (relevantItems.isEmpty()) {
                appendLine("- None explicitly specified")
            } else {
                relevantItems.forEach {
                    appendLine("- ${it.label} (Action: ${it.action?.name ?: "UNKNOWN"}, Supplier: ${it.supplier.name})${if (it.details.isNotBlank()) " - ${it.details}" else ""}")
                }
            }
            appendLine()
            appendLine("LINES ALREADY PRICED IN THIS TRADE:")
            if (linesInTrade.isEmpty()) {
                appendLine("- None yet")
            } else {
                linesInTrade.forEach {
                    appendLine("- ${it.description} (${it.qty} ${it.unit})")
                }
            }
            appendLine()
            appendLine("Output missing LINE blocks (maximum 6), or output exactly NONE if nothing is missing.")
        }

        val raw = try {
            session.generate(
                system = SYSTEM,
                user = userPrompt,
                maxTokens = 2200,
                temperature = 0.2,
                thinking = true
            )
        } catch (_: Throwable) {
            return emptyList()
        }

        val clean = raw.trim()
        if (clean.equals("NONE", ignoreCase = true) || clean.startsWith("NONE")) {
            return emptyList()
        }

        return LineExpander.parse(raw, trade).take(6)
    }
}
