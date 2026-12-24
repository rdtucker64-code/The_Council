package com.dmgallery.campfire.estimator.pdf

import android.content.Context
import com.dmgallery.campfire.estimator.*
import java.io.File

/**
 * Exports estimates and detailed scope breakdowns into the standardized 9-column CSV format:
 * Estimate_ID,Client,Category,Item_Description,Quantity,Unit,Unit_Price,Total,Project_Breakdown
 */
object EstimateCsvExporter {

    fun export(
        project: ProjectEntity,
        estimate: EstimateEntity,
        lines: List<EstimateLineEntity>,
        scopeItems: List<ScopeItemEntity> = emptyList(),
        fees: List<EstimateFeeEntity> = emptyList(),
        displayMode: String = estimate.displayMode
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Estimate_ID,Client,Category,Item_Description,Quantity,Unit,Unit_Price,Total,Project_Breakdown")

        val estId = "EST-${estimate.id.take(4)}"
        val client = project.name.ifBlank { "Client" }
        val breakdown = ProjectBreakdownNarrative.buildSummaryString(project, scopeItems, lines)
        val presentation = EstimateMath.present(lines, fees, displayMode, estimate.hideMarkup)

        if (displayMode == DisplayMode.PHASE_SUMMARY) {
            for (phase in presentation.phases) {
                val category = Phases.displayCategory(phase.phase)
                val breakdownText = escapeCsv(breakdown)

                // Labor (includes this phase's proportional markup share)
                sb.appendLine(
                    listOf(
                        escapeCsv(estId),
                        escapeCsv(client),
                        escapeCsv(category),
                        escapeCsv("Labor"),
                        escapeCsv("1"),
                        escapeCsv("Lot"),
                        escapeCsv(phase.labor.toString()),
                        escapeCsv(phase.labor.toString()),
                        breakdownText
                    ).joinToString(",")
                )

                // Material
                sb.appendLine(
                    listOf(
                        escapeCsv(estId),
                        escapeCsv(client),
                        escapeCsv(category),
                        escapeCsv("Material"),
                        escapeCsv("1"),
                        escapeCsv("Lot"),
                        escapeCsv(phase.materials.toString()),
                        escapeCsv(phase.materials.toString()),
                        breakdownText
                    ).joinToString(",")
                )
            }
        } else {
            for (phase in presentation.phases) {
                val category = Phases.displayCategory(phase.phase)
                var markupApplied = false
                for (line in phase.lines) {
                    val isLabor = line.unit.equals("HRS", ignoreCase = true) || (line.laborTotal > 0.0 && line.materialTotal == 0.0)
                    val desc = LineNamer.clean(line.description)
                    val qty = if (line.qty == line.qty.toLong().toDouble()) line.qty.toLong().toString() else line.qty.toString()
                    val unit = formatUnit(line.unit)
                    val total = if (isLabor) {
                        if (!markupApplied) {
                            markupApplied = true
                            Money.round(line.laborTotal + phase.markupShare)
                        } else {
                            line.laborTotal
                        }
                    } else {
                        line.materialTotal
                    }
                    val unitPrice = if (isLabor && line.qty > 0.0) Money.round(total / line.qty) else line.materialUnitCost

                    sb.appendLine(
                        listOf(
                            escapeCsv(estId),
                            escapeCsv(client),
                            escapeCsv(category),
                            escapeCsv(desc),
                            escapeCsv(qty),
                            escapeCsv(unit),
                            escapeCsv(unitPrice.toString()),
                            escapeCsv(total.toString()),
                            escapeCsv(breakdown)
                        ).joinToString(",")
                    )
                }
            }
        }

        return sb.toString()
    }

    fun exportToFile(
        context: Context,
        project: ProjectEntity,
        estimate: EstimateEntity,
        lines: List<EstimateLineEntity>,
        scopeItems: List<ScopeItemEntity> = emptyList(),
        fees: List<EstimateFeeEntity> = emptyList(),
        displayMode: String = estimate.displayMode
    ): File {
        val csvContent = export(project, estimate, lines, scopeItems, fees, displayMode)
        val safeName = project.name.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "Estimate" }
        val outDir = File(context.filesDir, "estimates").apply { mkdirs() }
        val outFile = File(outDir, "${safeName}_EST-${estimate.id.take(4)}.csv")
        outFile.writeText(csvContent, Charsets.UTF_8)
        return outFile
    }

    private fun formatUnit(unit: String): String = when (unit.uppercase()) {
        "HRS" -> "Hours"
        "EA" -> "Each"
        "LF" -> "Linear Ft"
        "SQFT" -> "Sq Ft"
        "LOT" -> "Lot"
        "LUMP SUM" -> "Lump Sum"
        "GAL" -> "Gallon"
        "SHEET", "SHEETS" -> "Sheets"
        "ROLL", "ROLLS" -> "Roll"
        "BOX", "BOXES" -> "Box"
        "TUBE", "TUBES" -> "Tubes"
        "PACK", "PACKS" -> "Pack"
        "BAG", "BAGS" -> "Bags"
        else -> unit.replaceFirstChar { it.uppercase() }
    }

    private fun escapeCsv(value: String): String {
        val containsSpecial = value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")
        return if (containsSpecial) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }
    }
}
