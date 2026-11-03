package com.dmgallery.campfire.estimator.pdf

import com.dmgallery.campfire.estimator.*

data class PhaseNarrative(
    val phaseName: String,
    val bullets: List<String>
)

object ProjectBreakdownNarrative {

    fun build(
        project: ProjectEntity,
        estimate: EstimateEntity,
        lines: List<EstimateLineEntity>,
        scopeItems: List<ScopeItemEntity>
    ): List<PhaseNarrative> {
        val brief = project.brief
        val spec = BriefSpecParser.parse(brief)

        // If it's a structural assembly (like a lean-to roof or deck), produce the SimplyWise narrative
        if (spec != null && spec.kind == "lean_to") {
            return listOf(buildLeanToNarrative(spec, brief))
        }

        // Group by workflow phases driven by the approved Scope of Work
        val phasesPresent = if (scopeItems.isNotEmpty()) {
            scopeItems.map { it.phase }.distinct().sortedBy { Phases.index(it) }
        } else {
            lines.map { it.phase }.distinct().sortedBy { Phases.index(it) }
        }

        if (phasesPresent.isEmpty()) {
            return listOf(
                PhaseNarrative(
                    phaseName = project.name.ifBlank { "Project Scope" },
                    bullets = listOf(
                        project.brief.ifBlank { "Complete all specified trade scope per project agreement." },
                        "All work to be performed in a professional, workmanlike manner according to standard trade practices.",
                        "Subcontractor to supply own standard hand and power tools as normal for the trade.",
                        "Estimated timeline subject to material availability and site access."
                    )
                )
            )
        }

        val result = mutableListOf<PhaseNarrative>()

        phasesPresent.forEach { phase ->
            val phaseScope = scopeItems.filter { it.phase.equals(phase, ignoreCase = true) }
            val phaseLines = lines.filter { it.phase.equals(phase, ignoreCase = true) }

            val bullets = mutableListOf<String>()

            if (phaseScope.isNotEmpty()) {
                phaseScope.forEach { item ->
                    val qtyStr = if (item.qty > 0.0) " (${trim(item.qty)} ${item.unit.uppercase()})" else ""
                    val noteStr = if (item.notes.isNotBlank()) " — Note: ${item.notes}" else ""
                    bullets += "${formatAction(item.description)}$qtyStr$noteStr."
                }
            } else if (phaseLines.isNotEmpty()) {
                phaseLines.forEach { line ->
                    val qtyStr = if (line.qty > 0.0) " (${trim(line.qty)} ${line.unit.uppercase()})" else ""
                    bullets += "${formatAction(line.description)}$qtyStr."
                }
            }

            bullets += "Verify all dimensions, bearing points, and structural clearances prior to installation."
            bullets += "All materials and fasteners for this phase to meet or exceed local building code requirements."

            result += PhaseNarrative(
                phaseName = Phases.display(phase),
                bullets = bullets
            )
        }

        // Append general terms to the last phase or as general scope notes
        val generalBullets = mutableListOf<String>()
        if (brief.contains("no permit", ignoreCase = true) || brief.contains("without permit", ignoreCase = true)) {
            generalBullets += "No permit required per owner; no inspection scheduled."
        } else {
            generalBullets += "Permit and municipal inspection fees handled per project contract terms."
        }
        generalBullets += "Tools and equipment excluded from this estimate; contractor to supply own hand and power tools as normal for the trade."
        generalBullets += "Estimated duration: standard schedule allowance including material delivery and site preparation."

        if (result.isNotEmpty()) {
            val last = result.last()
            result[result.size - 1] = last.copy(bullets = last.bullets + generalBullets)
        }

        return result
    }

    /**
     * Generates a concise single-string Project Breakdown summary matching the estimate CSV format,
     * e.g. "Demolition and Site Protection, Plumbing Installation and Repairs, Structural Preparation and Fixture Installation, Electrical and Ventilation, Drywall and Ceiling Repair, Shower Door Installation, Painting and Finishing"
     */
    fun buildSummaryString(
        project: ProjectEntity,
        scopeItems: List<ScopeItemEntity> = emptyList(),
        lines: List<EstimateLineEntity> = emptyList()
    ): String {
        val brief = project.brief
        val spec = BriefSpecParser.parse(brief)
        if (spec != null && spec.usable && spec.kind == "lean_to") {
            val span = spec.projectionFt.toInt()
            val length = spec.widthFt.toInt()
            val plies = when (spec.beamPlies) {
                2 -> "double"
                3 -> "triple"
                else -> "${spec.beamPlies}-ply"
            }
            return "Lean-To Roof Structure and Sheathing: construct ${span}ft x ${length}ft lean-to roof attached to barn for ATV storage, install 2x8 ledger board with flashing, $plies 2x8 beam on 4x4 pressure-treated posts with concrete deck blocks, 2x8 rafters at 4/12 pitch, and 5/8 in OSB sheathing"
        }

        val phases = if (scopeItems.isNotEmpty()) {
            scopeItems.map { it.phase }.distinct().sortedBy { Phases.index(it) }
        } else {
            lines.map { it.phase }.distinct().sortedBy { Phases.index(it) }
        }

        if (phases.isEmpty()) {
            return project.name.ifBlank { "Project Scope" }
        }

        return phases.map { Phases.displayBreakdown(it) }.distinct().joinToString(", ")
    }

    private fun buildLeanToNarrative(spec: AssemblySpec, brief: String): PhaseNarrative {
        val span = spec.projectionFt.toInt()
        val length = spec.widthFt.toInt()
        val area = (spec.projectionFt * spec.widthFt).toInt()
        val pitch = "4/12"
        val pliesWord = when (spec.beamPlies) {
            2 -> "double-ply"
            3 -> "triple-ply"
            4 -> "four-ply"
            else -> "${spec.beamPlies}-ply"
        }

        val bullets = mutableListOf<String>()

        bullets += "Construct a lean-to roof attached to the side of an existing barn, projecting approximately $span feet from the barn wall and spanning approximately $length feet wide, for covered outdoor storage of a side-by-side/ATV."
        bullets += "Roof pitch: $pitch rise per 12 inches of run (shallow pitch, greater than 4/12 as specified by owner, set at $pitch)."
        bullets += "Verify barn wall is solid, sound framing suitable for ledger attachment; confirm wall framing members at ledger location before fastening."
        bullets += "Install 2x8 ledger board, kiln-dried (KD), along the barn wall at the high side of the lean-to, approximately $length feet long, fastened into barn wall framing with structural lag screws or through-bolts at appropriate spacing and into studs/rim as applicable; include flashing at ledger to be installed as part of this scope if applicable."
        bullets += "Install $pliesWord 2x8 beam, kiln-dried (KD), supported on the posts, spanning approximately $length feet along the outer edge of the lean-to; fasten the three plies together with structural fasteners per code spacing."
        bullets += "Install 4x4 posts, pressure-treated ground contact rated, set on deck blocks (no footings); quantity to be determined by span and load requirements, approximately ${spec.postCount} posts along the beam; post-to-beam connections using appropriate post caps or brackets and post-to-deck-block connections using post bases."
        bullets += "Level and grade the sloped ground at post locations as needed so deck blocks sit level and at consistent elevation; excavation/grading for leveling is included in this scope to the extent it is performed by the carpenter (see note: heavy site grading may need separate evaluation)."
        bullets += "Install 2x8 rafters, kiln-dried (KD), at approximately 16 inches on center (or per design), spanning from ledger to beam at the $pitch pitch; install rafter hangers at ledger and bearing connections, and provide blocking/bridging as required."
        bullets += "Install 5/8 inch OSB/plywood sheathing (rated, exposure-rated for roof use) over rafters, cut to fit, with edges supported by blocking or staggered layout; fasten with ring-shank or equivalent roofing nails/screws per sheathing schedule (6 inches at edges, 12 inches in field)."
        bullets += "Overall roof area approximately $area square feet ($span ft x $length ft) plus slope allowance; approximately 1 sheet of 4x8 sheathing plus additional for $length ft width and slope length."

        if (spec.exclusions.contains("roofing") || brief.contains("no roofing", ignoreCase = true) || brief.contains("no shingle", ignoreCase = true)) {
            bullets += "Roof surface left as sheathing only; no roofing material, underlayment, or roof covering is included in this scope (owner preference)."
        }

        bullets += "No permit required per owner; no inspection scheduled."
        bullets += "Tools and equipment (auger, post level, scaffolding, lift) are excluded from this estimate; subcontractor to supply own hand and power tools as normal for the trade."
        bullets += "Estimated duration: 2 days, including allowance for idle time such as material delivery or setup."

        return PhaseNarrative(
            phaseName = "Lean-To Roof Structure and Sheathing",
            bullets = bullets
        )
    }

    private fun formatAction(desc: String): String {
        val t = desc.trim()
        val startsWithVerb = listOf("install", "construct", "build", "demo", "remove", "frame", "prep", "pour", "hang", "apply", "run", "verify", "level")
            .any { t.startsWith(it, ignoreCase = true) }
        return if (startsWithVerb) t else "Install $t"
    }

    private fun trim(d: Double): String =
        if (d == d.toLong().toDouble()) d.toLong().toString() else d.toString()
}
