package com.dmgallery.campfire.estimator

import java.util.UUID

/**
 * SCOPE-DRIVEN COST CALCULATOR
 * ─────────────────────────────────────────────────────────────────────────────
 * Calculates project costs strictly from approved Scope of Work items.
 *
 * For each approved task in each approved phase:
 *  1. Resolves required labor (hours & trade rate).
 *  2. Resolves required materials (quantity, unit, and unit cost from CostBook / receipts).
 *  3. Computes material waste and project fees.
 *
 * Prevents guessing or hallucinating arbitrary estimate lines: every cost line
 * traces directly to an approved scope task.
 */
object ScopeCostCalculator {

    data class CostCalculationResult(
        val projectId: String,
        val estimateId: String,
        val lines: List<EstimateLineEntity>,
        val fees: List<EstimateFeeEntity>,
        val warnings: List<String> = emptyList(),
        val gaps: List<String> = emptyList()
    )

    suspend fun calculate(
        projectId: String,
        estimateId: String,
        scope: ScopeWorkflow,
        costBookDao: CostBookDao,
        answerEffects: AnswerEffects = AnswerEffects(),
        session: LlmSession? = null
    ): CostCalculationResult {
        val durationDays = answerEffects.takeoff[TakeoffKeys.DURATION_DAYS]
            ?: answerEffects.raw["q_duration"]?.let { ScopeGenerator.findExplicitDuration(it) ?: Regex("""\d+(?:\.\d+)?""").find(it)?.value?.toDoubleOrNull() }
            ?: answerEffects.raw["duration"]?.let { ScopeGenerator.findExplicitDuration(it) ?: Regex("""\d+(?:\.\d+)?""").find(it)?.value?.toDoubleOrNull() }
            ?: ScopeGenerator.findExplicitDuration(scope.brief)
            ?: answerEffects.notes.firstNotNullOfOrNull { ScopeGenerator.findExplicitDuration(it) }

        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = projectId,
            estimateId = estimateId,
            scope = scope,
            costBookDao = costBookDao,
            session = session,
            answerEffects = answerEffects,
            durationDays = durationDays
        )

        return CostCalculationResult(
            projectId = projectId,
            estimateId = estimateId,
            lines = result.lines,
            fees = result.fees,
            warnings = result.warnings,
            gaps = result.gaps
        )
    }

    const val HARDWARE_ALLOWANCE_CAP = 35.0
    const val GENERIC_ALLOWANCE_CAP = 50.0

    private val DOOR_OR_WINDOW_UNIT_REGEX = Regex(
        """\b(?:pre[\s-]?hung|door\s+(?:unit|slab|frame|assembly)|(?:entry|exterior|interior|storm|patio|french|bifold|pocket|sliding)\s+door|replacement\s+window|window\s+unit|double[\s-]?hung|casement\s+window|awning\s+window)\b""",
        RegexOption.IGNORE_CASE
    )

    private val WHOLE_DOOR_OR_WINDOW_TASK_REGEX = Regex(
        """\b(?:pre[\s-]?hung|door\s+(?:unit|slab)|(?:install|replace|hang|frame)\s+(?:a\s+|new\s+|the\s+)?(?:(?:exterior|interior|entry|storm|patio|french|bifold|pocket)\s+)?door\b|replacement\s+window|window\s+unit|(?:install|replace)\s+(?:a\s+|new\s+|the\s+)?window\b)\b""",
        RegexOption.IGNORE_CASE
    )

    private val HARDWARE_ACCESSORY_REGEX = Regex(
        """\b(?:hinges?|handles?|pulls?|knobs?|latch(?:es)?|locksets?|deadbolts?|strike\s+plates?|door\s+sweeps?|weatherstrip(?:ping)?|gaskets?|rollers?|brackets?|towel\s+bars?|robe\s+hooks?|hardware|accessories|door\s+stops?|bumpers?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val CURE_OR_DRY_TIME_REGEX = Regex(
        """\b(?:cure|curing|dry|drying|set|setting|wait|waiting|allow)\b""",
        RegexOption.IGNORE_CASE
    )

    fun isDoorOrWindowUnitDescription(text: String): Boolean =
        DOOR_OR_WINDOW_UNIT_REGEX.containsMatchIn(text)

    private val REMOVE_ACTION_REGEX = Regex("""\b(?:remove|removing|removal|demolish|demolition|tear\s+out)\b""", RegexOption.IGNORE_CASE)
    private val SHOWER_PRIMARY_NOUN = Regex("""\b(?:pan|base|stall|enclosure|surround)\b""", RegexOption.IGNORE_CASE)
    private val SHOWER_PRIMARY_EXCLUDE = Regex(
        """\b(?:secure|fasten\w*|hardware|hinges?|handles?|curtain|rods?|seal|silicone|caulk\w*|drain\w*|valves?|move|relocate|test|trim\s*kit)\b""",
        RegexOption.IGNORE_CASE
    )

    /** "Install new shower pan/base" / "Install corner shower stall enclosure components" — the primary unit itself. */
    fun isShowerPrimaryInstallTask(description: String): Boolean {
        val d = description.lowercase()
        return d.contains("shower") && SHOWER_PRIMARY_NOUN.containsMatchIn(d) &&
            Regex("""\b(?:install|set|replace|mount|assemble)\b""").containsMatchIn(d) &&
            !SHOWER_PRIMARY_EXCLUDE.containsMatchIn(d)
    }

    fun isHardwareOrAccessoryOnlyTask(description: String): Boolean {
        val d = description.lowercase()
        if (!HARDWARE_ACCESSORY_REGEX.containsMatchIn(d)) return false
        if (WHOLE_DOOR_OR_WINDOW_TASK_REGEX.containsMatchIn(d)) return false
        return true
    }

    /**
     * True only when an unmeasured scope task genuinely requires a physical
     * dimension (sq ft, linear ft, sheet count, gallons) to price.
     * Inspect/verify, dispose/haul, disconnect/cap/reconnect, conditional drain moves,
     * secure/fasten/seal, and hardware-only tasks do NOT need measurements.
     */
    fun taskNeedsDimension(item: ScopeTaskItem, phaseId: String): Boolean {
        if (item.qtyKnown) return false
        val desc = item.description.lowercase()
        val phase = phaseId.lowercase()
        val unit = item.unit.lowercase().trim()

        val isNonDimensionalAction =
            desc.contains("inspect") || desc.contains("verify") || desc.contains("check") ||
                desc.contains("walkthrough") || desc.contains("confirm") || desc.contains("assess") ||
                desc.contains("evaluate") || desc.contains("pressure test") || desc.contains("leak test") ||
                desc.contains("test ") || desc.endsWith("test") ||
                desc.contains("dispose") || desc.contains("disposal") || desc.contains("haul") ||
                desc.contains("dump") || desc.contains("debris") ||
                desc.contains("clean") || desc.contains("sweep") || desc.contains("vacuum") ||
                desc.contains("wipe") || desc.contains("protect") || desc.contains("cover") ||
                desc.contains("tarp") || desc.contains("drop cloth") || desc.contains("mobilize") ||
                desc.contains("move furniture") || desc.contains("clear site") || desc.contains("clear work") ||
                desc.contains("disconnect") || desc.contains("reconnect") || desc.contains("shut off") ||
                desc.contains("turn off") || desc.contains("cap existing") || desc.contains("safely cap") ||
                desc.contains("if needed") || desc.contains("if required") || desc.contains("as needed") ||
                desc.contains("if necessary") ||
                ((desc.contains("move") || desc.contains("relocate") || desc.contains("adjust")) && desc.contains("drain")) ||
                desc.contains("secure") || Regex("""\bfasten(?:ing|ed)?\b""").containsMatchIn(desc) || desc.contains("anchor") ||
                desc.contains("level") || desc.contains("plumb") || desc.contains("align") ||
                desc.contains("shim") || desc.contains("tighten") || desc.contains("silicone") ||
                desc.contains("caulk") || desc.contains("sealant") || desc.contains("seal seams") ||
                desc.contains("seal perimeter") ||
                isHardwareOrAccessoryOnlyTask(desc)

        if (isNonDimensionalAction) return false

        // Demo, site prep, and cleanup tasks are non-dimensional unless explicitly measured in sqft
        if (phase == Phases.DEMO || phase.contains("demo") ||
            phase == Phases.SITEPREP || phase.contains("site_prep") ||
            phase == Phases.CLEANUP || phase.contains("cleanup")
        ) {
            return false
        }

        // Single-unit fixture / enclosure / valve tasks don't need area/linear measurements
        if (unit in setOf("lot", "hrs", "hours", "hr", "day", "days")) return false
        if (unit == "ea" && (
                desc.contains("shower") || desc.contains("enclosure") || desc.contains("pan") ||
                    desc.contains("stall") || desc.contains("tub") || desc.contains("toilet") ||
                    desc.contains("vanity") || desc.contains("faucet") || desc.contains("valve") ||
                    desc.contains("drain") || desc.contains("trim kit")
                )
        ) {
            return false
        }

        if (unit in setOf("sqft", "sq ft", "sq", "square", "lf", "lnft", "sheet", "sheets", "gal")) {
            return true
        }

        val dimensionalKeyword = desc.contains("paint") || desc.contains("primer") ||
            desc.contains("drywall") || desc.contains("sheetrock") || desc.contains("patch") ||
            desc.contains("backer") || desc.contains("siding") || desc.contains("roof") ||
            desc.contains("shingle") || desc.contains("flooring") || desc.contains("lvp") ||
            desc.contains("tile") || desc.contains("baseboard") || desc.contains("molding") ||
            desc.contains("starter strip") || desc.contains("j-channel") || desc.contains("housewrap") ||
            desc.contains("insulation") || desc.contains("sheathing") || desc.contains("decking")
        return dimensionalKeyword
    }

    fun estimateLaborHours(item: ScopeTaskItem, phaseId: String): Double {
        val desc = item.description.lowercase()
        val phase = phaseId.lowercase()
        val trade = item.trade.lowercase()

        // Cleanup / walkthrough / protection tasks are always small fixed allowances even if a takeoff unit was mis-assigned
        if (desc.contains("cleanup") || desc.contains("clean up") || desc.contains("final clean") ||
            desc.contains("walkthrough") || desc.contains("vacuum") || desc.contains("sweep")
        ) {
            return if (desc.contains("magnetic") || desc.contains("sweep")) 1.0 else 1.5
        }
        if (desc.contains("drop cloth") || desc.contains("tarp") || desc.contains("runner") ||
            (desc.contains("protect") && (desc.contains("floor") || desc.contains("area") || desc.contains("surface")))
        ) {
            return 0.5
        }

        // Check if explicit labor duration is mentioned (e.g. "2 days", "4 hours"), ignoring cure/dry wait times
        if (!CURE_OR_DRY_TIME_REGEX.containsMatchIn(desc)) {
            val daysMatch = Regex("""(\d+(?:\.\d+)?)\s*days?""").find(desc)
            if (daysMatch != null) {
                val days = daysMatch.groupValues[1].toDoubleOrNull() ?: 1.0
                return (days * 8.0).coerceIn(1.0, 40.0)
            }
            val hrsMatch = Regex("""(\d+(?:\.\d+)?)\s*(?:hrs?|hours?)""").find(desc)
            if (hrsMatch != null) {
                return (hrsMatch.groupValues[1].toDoubleOrNull() ?: 4.0).coerceIn(0.5, 12.0)
            }
        }
        if (item.unit.equals("hrs", ignoreCase = true) || item.unit.equals("hours", ignoreCase = true)) {
            return item.qty.coerceIn(0.5, 12.0)
        }

        // Domain & trade specific labor estimations
        return when {
            // Foundation & Post Supports
            phase == Phases.FOUNDATION || phase.contains("foundation") || desc.contains("deck block") || desc.contains("pier block") || desc.contains("footing") -> {
                when {
                    desc.contains("gravel") || desc.contains("stone") || desc.contains("leveling pad") -> (item.qty * 0.3).coerceIn(0.5, 3.0)
                    desc.contains("deck block") || desc.contains("pier block") -> (item.qty * 0.4).coerceIn(0.5, 4.0)
                    desc.contains("post") && (desc.contains("install") || desc.contains("base") || desc.contains("erect")) -> (item.qty * 0.5).coerceIn(1.0, 4.0)
                    desc.contains("concrete") || desc.contains("pour") -> (item.qty * 1.5).coerceIn(2.0, 8.0)
                    else -> 1.0
                }
            }

            // Flooring
            Phases.isFinishFlooring(phaseId, item.description) -> {
                when {
                    desc.contains("underlayment") || desc.contains("subfloor") || desc.contains("prep") || desc.contains("patch") -> {
                        (item.qty * 0.015).coerceAtLeast(2.0)
                    }
                    desc.contains("tile") -> (item.qty * 0.08).coerceAtLeast(4.0)
                    else -> (item.qty * 0.045).coerceAtLeast(3.0)
                }
            }

            // Fine Woodworking / Furniture / Chessboards
            phase.contains("milling") || desc.contains("milling") || desc.contains("joint and plane") -> 4.0
            phase.contains("joinery") || desc.contains("joinery") || desc.contains("glue-up") || desc.contains("crosscut") -> 6.0
            phase.contains("finishing") || desc.contains("hand-rubbed") || desc.contains("oil-wax") -> 4.0
            desc.contains("buff") || desc.contains("felt") || desc.contains("corner feet") -> 1.5

            // Log Cabin Repair
            phase.contains("log") || desc.contains("log") || desc.contains("chink") -> {
                when {
                    desc.contains("dutchman") || desc.contains("timber restoration") || desc.contains("timber repair") -> 6.0
                    desc.contains("chink") || desc.contains("backer rod") -> 4.5
                    desc.contains("stain") || desc.contains("preservative") -> 3.5
                    else -> 2.0
                }
            }

            // Automotive
            trade.contains("mechanic") || phase.contains("diagnostics") || phase.contains("mechanical") || phase.contains("component_installation") -> {
                when {
                    desc.contains("diagnostic") || desc.contains("rack") || desc.contains("inspection") -> 1.5
                    desc.contains("disassembl") || desc.contains("drain") -> 2.5
                    desc.contains("install") || desc.contains("replacement") || desc.contains("torque") -> 3.5
                    desc.contains("fluid") || desc.contains("bleed") || desc.contains("road test") -> 1.5
                    else -> 1.5
                }
            }

            // Hauling / Dump Runs
            trade.contains("labor") || phase.contains("staging_loading") || phase.contains("transport_disposal") || desc.contains("dump") || desc.contains("haul") -> {
                when {
                    desc.contains("load") || desc.contains("stage") || desc.contains("sort") -> 3.0
                    desc.contains("transport") || desc.contains("disposal") || desc.contains("offload") -> 2.5
                    desc.contains("sweep") || desc.contains("rake") -> 1.0
                    else -> 1.5
                }
            }

            // Exterior Siding & Cladding
            phase == Phases.SIDING || phase.contains("siding") || desc.contains("siding") || desc.contains("clapboard") || desc.contains("hardie") || desc.contains("housewrap") || desc.contains("tyvek") -> {
                when {
                    desc.contains("housewrap") || desc.contains("tyvek") || desc.contains("weather barrier") -> {
                        if (item.unit.equals("sqft", ignoreCase = true)) (item.qty * 0.01).coerceAtLeast(2.0) else 4.0
                    }
                    item.unit.equals("sqft", ignoreCase = true) -> (item.qty * 0.055).coerceAtLeast(8.0)
                    item.unit.equals("sq", ignoreCase = true) || item.unit.equals("square", ignoreCase = true) -> (item.qty * 5.5).coerceAtLeast(8.0)
                    else -> 8.0
                }
            }

            // Finish Carpentry & Trim
            phase == Phases.FINISH_CARPENTRY || desc.contains("baseboard") || desc.contains("trim") || desc.contains("molding") -> {
                when {
                    (desc.contains("decking") || desc.contains("deck board") || desc.contains("redeck") || desc.contains("re-deck")) &&
                        !desc.contains("remove") && !desc.contains("demo") -> {
                        if (item.unit.equals("sqft", ignoreCase = true) && item.qty > 0.0) (item.qty * 0.075).coerceIn(6.0, 32.0) else 12.0
                    }
                    (desc.contains("railing") || desc.contains("baluster") || desc.contains("handrail")) &&
                        !desc.contains("remove") && !desc.contains("demo") -> {
                        if (item.unit.equals("lf", ignoreCase = true) && item.qty > 0.0) (item.qty * 0.25).coerceIn(4.0, 20.0) else 8.0
                    }
                    (desc.contains("stair") || desc.contains("stringer") || desc.contains("tread")) &&
                        !desc.contains("remove") && !desc.contains("demo") -> 6.0
                    item.unit == "lf" -> (item.qty * 0.06).coerceAtLeast(2.0)
                    else -> 3.5
                }
            }

            // Decking, Railings & Stairs (when placed in framing/decking/carpentry phase)
            (desc.contains("decking") || desc.contains("deck board") || desc.contains("redeck") || desc.contains("re-deck")) &&
                !desc.contains("remove") && !desc.contains("demo") && !phase.contains("demo") -> {
                if (item.unit.equals("sqft", ignoreCase = true) && item.qty > 0.0) (item.qty * 0.075).coerceIn(6.0, 32.0) else 12.0
            }
            (desc.contains("railing") || desc.contains("baluster") || desc.contains("handrail")) &&
                !desc.contains("remove") && !desc.contains("demo") && !phase.contains("demo") -> {
                if (item.unit.equals("lf", ignoreCase = true) && item.qty > 0.0) (item.qty * 0.25).coerceIn(4.0, 20.0) else 8.0
            }
            (desc.contains("stair") || desc.contains("stringer") || desc.contains("tread")) &&
                !desc.contains("remove") && !desc.contains("demo") && !phase.contains("demo") -> 6.0

            // Framing / Structural
            phase == Phases.FRAMING || phase.contains("framing") || phase.contains("structural") || desc.contains("rafter") || desc.contains("sheathing") || desc.contains("ledger") || desc.contains("beam") -> {
                when {
                    desc.contains("jack") || (desc.contains("raise") && desc.contains("deck")) -> 4.0
                    desc.contains("hanger") -> if (item.qty > 1.0) (item.qty * 0.12).coerceIn(2.0, 6.0) else 4.0
                    desc.contains("front rim") || desc.contains("rim joist") || desc.contains("blocking") || desc.contains("cut back") -> 6.0
                    desc.contains("post") && (desc.contains("install") || desc.contains("replace") || desc.contains("support")) -> {
                        if (item.qty > 1.0) (item.qty * 0.75).coerceIn(2.0, 10.0) else 4.0
                    }
                    desc.contains("rafter") -> (item.qty * 0.35).coerceIn(1.5, 8.0)
                    desc.contains("sheathing") -> (item.qty * 0.025).coerceIn(1.0, 6.0)
                    desc.contains("ledger") -> (item.qty * 0.12).coerceIn(1.0, 4.0)
                    desc.contains("beam") -> (item.qty * 0.15).coerceIn(1.5, 5.0)
                    desc.contains("backing") || desc.contains("niche") -> 2.5
                    else -> 2.0
                }
            }

            // Drywall
            phase == Phases.DRYWALL || phase.contains("drywall") || desc.contains("drywall") || desc.contains("sheetrock") -> {
                when {
                    item.unit.equals("sqft", ignoreCase = true) -> (item.qty * 0.05).coerceIn(2.0, 12.0)
                    item.unit.equals("sheet", ignoreCase = true) || item.unit.equals("sheets", ignoreCase = true) -> (item.qty * 1.2).coerceIn(2.0, 12.0)
                    desc.contains("patch") || desc.contains("repair") -> 2.5
                    else -> 3.0
                }
            }

            // Paint
            phase == Phases.PAINT || phase.contains("paint") || desc.contains("paint") || desc.contains("primer") -> {
                when {
                    desc.contains("clean") || desc.contains("touch up") || desc.contains("touch-up") -> 1.5
                    item.unit.equals("sqft", ignoreCase = true) -> (item.qty * 0.03).coerceIn(2.0, 12.0)
                    else -> 2.5
                }
            }

            // Roofing
            phase == Phases.ROOFING || phase.contains("roof") || desc.contains("roof") || desc.contains("shingle") -> {
                when {
                    desc.contains("flashing") || desc.contains("drip edge") -> 1.0
                    desc.contains("underlayment") -> (item.qty * 0.015).coerceIn(0.5, 3.0)
                    else -> (item.qty * 0.035).coerceIn(1.5, 8.0)
                }
            }

            // Plumbing
            phase == Phases.PLUMBING || phase.contains("plumb") || desc.contains("plumb") || desc.contains("drain") || desc.contains("valve") -> {
                when {
                    desc.contains("relocate") && desc.contains("drain") -> 5.0
                    desc.contains("valve") -> 3.5
                    desc.contains("pressure test") -> 1.0
                    desc.contains("trim kit") || desc.contains("head") -> 1.5
                    else -> 1.5
                }
            }

            // Electrical
            phase == Phases.ELECTRICAL || phase.contains("elect") || desc.contains("elect") || desc.contains("wire") -> {
                if (desc.contains("panel")) 6.0 else 3.0
            }

            // Site Prep / Demo / Cleanup / Fixtures
            phase == Phases.SITEPREP || phase.contains("site_prep") || desc.contains("site prep") || desc.contains("mobilize") -> {
                when {
                    desc.contains("drop cloth") || desc.contains("tarp") || desc.contains("runner") || desc.contains("protection") -> 0.5
                    desc.contains("grade") || desc.contains("grading") || desc.contains("level ground") -> 1.5
                    desc.contains("clear") || desc.contains("move furniture") -> 1.0
                    else -> 1.0
                }
            }
            phase == Phases.FOUNDATION || phase.contains("foundation") || desc.contains("deck block") || desc.contains("pier block") || desc.contains("footing") -> {
                when {
                    desc.contains("deck block") || desc.contains("pier block") -> (item.qty * 0.4).coerceIn(0.5, 4.0)
                    desc.contains("gravel") || desc.contains("stone") || desc.contains("leveling pad") -> (item.qty * 0.3).coerceIn(0.5, 3.0)
                    desc.contains("post") && (desc.contains("install") || desc.contains("base") || desc.contains("erect")) -> (item.qty * 0.5).coerceIn(1.0, 4.0)
                    desc.contains("concrete") || desc.contains("pour") -> (item.qty * 1.5).coerceIn(2.0, 8.0)
                    else -> 1.0
                }
            }
            phase == Phases.DEMO || phase.contains("demo") || desc.contains("demo") || desc.contains("tear out") -> when {
                desc.contains("tub") || desc.contains("shower") -> 5.0
                (desc.contains("deck") || desc.contains("railing")) && item.unit.equals("sqft", ignoreCase = true) && item.qty > 0.0 ->
                    (item.qty * 0.025).coerceIn(4.0, 10.0)
                desc.contains("deck") || desc.contains("railing") -> 2.5
                else -> 3.5
            }
            phase == Phases.FIXTURES || phase.contains("fixture") || phase.contains("shower") || phase.contains("enclosure") ||
                ((desc.contains("shower") || desc.contains("enclosure") || desc.contains("shower pan")) &&
                    (desc.contains("install") || desc.contains("set") || desc.contains("mount") || desc.contains("assemble") || desc.contains("secure") || desc.contains("seal") || desc.contains("hardware"))) -> {
                when {
                    isHardwareOrAccessoryOnlyTask(desc) -> 1.5
                    desc.contains("seal") || desc.contains("caulk") || desc.contains("silicone") -> 1.0
                    desc.contains("enclosure") || desc.contains("glass") || desc.contains("surround") || desc.contains("wall panel") -> 5.0
                    desc.contains("pan") || desc.contains("base") || desc.contains("stall") || desc.contains("shower") || desc.contains("tub") -> 5.5
                    else -> 3.5
                }
            }
            phase == Phases.CLEANUP || phase.contains("cleanup") || desc.contains("cleanup") || desc.contains("vacuum") || desc.contains("walkthrough") -> if (desc.contains("magnetic") || desc.contains("sweep")) 1.0 else 1.5

            else -> 1.5
        }
    }

    fun isMaterialRequired(item: ScopeTaskItem, phaseId: String): Boolean {
        val desc = item.description.lowercase()
        val phase = phaseId.lowercase()

        val hasMaterialActionWord = desc.contains("fill") || desc.contains("patch") || desc.contains("install") ||
            desc.contains("apply") || desc.contains("repair") || desc.contains("lay") ||
            desc.contains("hang") || desc.contains("mount") || desc.contains("frame") ||
            desc.contains("tile") || desc.contains("paint") || desc.contains("pour") ||
            (desc.contains("drain") && (desc.contains("move") || desc.contains("relocate") || desc.contains("connect")) &&
                !desc.contains("disconnect") && !desc.contains("cap "))

        // Pure labor-only tasks (demo, removal, haul-away, cleanup, walkthroughs, inspections, alignment, disconnect/cap)
        if (!hasMaterialActionWord && (
            phase == Phases.DEMO || phase.contains("demo") ||
            phase == Phases.CLEANUP || phase.contains("cleanup") ||
            phase == Phases.SITEPREP || phase.contains("site_prep") ||
            desc.contains("demo") || desc.contains("demolition") || desc.contains("remove") ||
            desc.contains("removal") || desc.contains("tear out") || desc.contains("rip out") ||
            desc.contains("haul") || desc.contains("haul-away") || desc.contains("dispose") ||
            desc.contains("disposal") || desc.contains("dumpster") || desc.contains("trash") ||
            desc.contains("clean") || desc.contains("cleanup") || desc.contains("debris") ||
            desc.contains("vacuum") || desc.contains("sweep") || desc.contains("wipe") ||
            desc.contains("walkthrough") || desc.contains("inspection") || desc.contains("inspect") ||
            desc.contains("verify") || desc.contains("align") || desc.contains("alignment") ||
            desc.contains("check") || desc.contains("test") || desc.contains("measure") ||
            desc.contains("layout") || desc.contains("clear site") || desc.contains("clear work") ||
            desc.contains("mobilize") || desc.contains("staging") || desc.contains("move furniture") ||
            desc.contains("disconnect") || desc.contains("safely cap") || desc.contains("shut off") ||
            desc.contains("turn off") || desc.contains("reconnect")
        )) {
            return false
        }

        return true
    }

    data class MaterialSpec(val name: String, val unit: String, val qty: Double, val defaultPrice: Double)

    fun resolveMaterialRequirement(
        item: ScopeTaskItem,
        phaseId: String,
        contextBrief: String = "",
        isPhaseSalvaged: Boolean = false
    ): MaterialSpec {
        val desc = item.description.lowercase()
        val phase = phaseId.lowercase()
        val trade = item.trade.lowercase()
        val contextLower = contextBrief.lowercase()
        val combinedDisposalContext = "$desc $contextLower"

        val hasDumpster = combinedDisposalContext.contains("dumpster")
        val isOnSiteDisposal = !hasDumpster && (
            Regex("""\b(dump(?:ed|ing)?|dispose[d]?|leave|left|pile[d]?|scatter|mulch|compost)\b[^.\n]{0,40}\bon[- ]?site\b""").containsMatchIn(combinedDisposalContext) ||
            Regex("""\bon[- ]?site\b[^.\n]{0,30}\b(dump(?:ed|ing)?|disposal|pile|compost|clippings)\b""").containsMatchIn(combinedDisposalContext) ||
            combinedDisposalContext.contains("no dump fee") ||
            combinedDisposalContext.contains("no haul") ||
            combinedDisposalContext.contains("client disposal")
        )

        val yardTerms = listOf(
            "lawn", "grass", "mow", "bush", "shrub", "hedge", "tree", "branch",
            "weed", "leaf", "leaves", "clipping", "prune", "pruning", "yard",
            "garden", "landscap", "foliage", "brush", "overgrown", "overgrowth"
        )
        val isYardOrLandscapingTask = yardTerms.any { desc.contains(it) || phase.contains(it) || trade.contains(it) } ||
            (yardTerms.any { contextLower.contains(it) } && (phase == Phases.CLEANUP || phase.contains("cleanup") || phase.contains("site") || phase.contains("prep") || desc.contains("trim") || desc.contains("edge") || desc.contains("blow") || desc.contains("rake") || desc.contains("clear")))

        // 1. CLEANUP check
        if (phase == Phases.CLEANUP || phase.contains("cleanup") || desc.contains("cleanup") || desc.contains("sweep") || desc.contains("vacuum") || desc.contains("walkthrough")) {
            if (isOnSiteDisposal || (isYardOrLandscapingTask && !desc.contains("bag"))) {
                return MaterialSpec("", "", 0.0, 0.0)
            }
            return MaterialSpec("Heavy-Duty 42-Gal. Contractor Trash Bags", "pack", 1.0, 33.17)
        }

        // 2. SITEPREP check (tarps, drop cloths, runners, dust barriers are contractor-owned tools/supplies, NEVER billed)
        if (phase == Phases.SITEPREP || phase.contains("site_prep") || phase.contains("prep") || phase.contains("staging")) {
            return when {
                desc.contains("sand") || desc.contains("fill dirt") -> MaterialSpec("Leveling Sand Fill", "bag", 2.0, 11.00)
                else -> MaterialSpec("", "", 0.0, 0.0)
            }
        }

        // 3. DEMO check
        if (phase == Phases.DEMO || phase.contains("demo") || desc.contains("demolish") || desc.contains("tear out") || REMOVE_ACTION_REGEX.containsMatchIn(desc)) {
            if (isOnSiteDisposal || (isYardOrLandscapingTask && !hasDumpster && !desc.contains("bag"))) {
                return MaterialSpec("", "", 0.0, 0.0)
            }
            return if (desc.contains("dumpster") || desc.contains("dump fee") || desc.contains("disposal")) {
                MaterialSpec("Debris disposal and dump fee", "lot", 1.0, 150.00)
            } else {
                MaterialSpec("Heavy-Duty 42-Gal. Contractor Trash Bags", "pack", 1.0, 33.17)
            }
        }

        // 4. SALVAGED / REUSED Check (task-level or phase-wide — never match bare "existing" like "into existing rough openings")
        val isTaskSalvaged = desc.contains("salvage") || desc.contains("reinstall") || desc.contains("reuse") ||
            desc.contains("keep existing") || desc.contains("repurpose") || desc.contains("reinstalled")
        val isSalvagedOrReused = isTaskSalvaged || isPhaseSalvaged || contextLower.contains("reinstall baseboard") || contextLower.contains("salvage baseboard")

        if (isSalvagedOrReused && (Phases.isFinishFlooring(phaseId, item.description) || phase == Phases.FINISH_CARPENTRY || desc.contains("baseboard") || desc.contains("trim"))) {
            if (desc.contains("paint") || desc.contains("enamel") || desc.contains("finish")) {
                return MaterialSpec("1 Qt. Semi-Gloss Enamel Trim Paint", "can", 1.0, 24.50)
            }
            return MaterialSpec("", "", 0.0, 0.0)
        }

        // 4.4. The shower pan/base / enclosure unit itself is a named primary (so brief-level supply status can find it)
        if (isShowerPrimaryInstallTask(desc)) {
            return if (desc.contains("pan") || desc.contains("base")) {
                MaterialSpec("Shower pan/base", "ea", 1.0, 350.00)
            } else {
                MaterialSpec("Shower stall enclosure unit", "ea", 1.0, 450.00)
            }
        }
        if (desc.contains("shower") && (desc.contains("secure") || desc.contains("fasten")) && !isHardwareOrAccessoryOnlyTask(desc)) {
            return MaterialSpec("Shower enclosure fasteners & anchors", "lot", 1.0, 15.00)
        }
        if (desc.contains("curtain")) {
            return MaterialSpec("Shower curtain rod and curtain", "ea", 1.0, 25.00)
        }

        // 4.5. Hardware / accessory-only tasks (e.g., "Install door hinges and handles") must NEVER resolve to a whole door/window unit
        if (isHardwareOrAccessoryOnlyTask(desc)) {
            return MaterialSpec("Mounting hardware, fasteners & silicone sealant", "lot", 1.0, 25.00)
        }

        return when {
            // Foundation & Post Supports
            phase == Phases.FOUNDATION || phase.contains("foundation") || desc.contains("deck block") || desc.contains("pier block") || desc.contains("footing") -> {
                when {
                    desc.contains("gravel") || desc.contains("crushed stone") || desc.contains("paver base") -> {
                        MaterialSpec("Crushed Stone / Paver Base Gravel", "bag", item.qty.coerceAtLeast(1.0), 14.26)
                    }
                    desc.contains("deck block") || desc.contains("pier block") -> {
                        MaterialSpec("Concrete Deck Block 10 in. x 10 in. x 8 in.", "ea", item.qty.coerceAtLeast(1.0), 18.34)
                    }
                    desc.contains("post base") || desc.contains("bracket") -> {
                        MaterialSpec("Galvanized 4x4 Post Base Anchor Bracket", "ea", item.qty.coerceAtLeast(1.0), 12.50)
                    }
                    desc.contains("concrete") || desc.contains("pour") || desc.contains("sonotube") -> {
                        MaterialSpec("50 lb. Fast-Setting Concrete Mix", "bag", (item.qty * 2.0).coerceAtLeast(2.0), 7.85)
                    }
                    else -> {
                        MaterialSpec("Concrete Deck Block 10 in. x 10 in. x 8 in.", "ea", item.qty.coerceAtLeast(1.0), 18.34)
                    }
                }
            }

            // Flooring
            Phases.isFinishFlooring(phaseId, item.description) -> {
                when {
                    desc.contains("underlayment") || desc.contains("vapor barrier") -> {
                        MaterialSpec("Acoustic Vapor Barrier Underlayment", "sqft", item.qty.coerceAtLeast(1.0), 0.45)
                    }
                    desc.contains("subfloor") || desc.contains("patch") || desc.contains("level") || desc.contains("repair") || desc.contains("uneven") -> {
                        MaterialSpec("Feather-Finish Floor Patch Compound (25 lb bag)", "bag", 2.0, 18.50)
                    }
                    desc.contains("tile") -> {
                        MaterialSpec("Ceramic / Porcelain Floor Tile and Thinset", "sqft", item.qty.coerceAtLeast(1.0), 4.60)
                    }
                    else -> {
                        MaterialSpec("Luxury Vinyl Plank (LVP) Flooring Cartons", "sqft", item.qty.coerceAtLeast(1.0), 2.85)
                    }
                }
            }

            // Baseboards & Trim (never match bush/hedge/lawn trimming, and never emit flooring transitions outside trim/flooring)
            !isYardOrLandscapingTask && (
                phase == Phases.FINISH_CARPENTRY ||
                desc.contains("baseboard") ||
                ((desc.contains("threshold") || desc.contains("transition")) && (phase == Phases.FINISH_CARPENTRY || Phases.isFinishFlooring(phaseId, item.description))) ||
                desc.contains("molding") ||
                desc.contains("moulding") ||
                desc.contains("casing") ||
                desc.contains("quarter round") ||
                desc.contains("shoe mold") ||
                (Regex("""\btrim\b""").containsMatchIn(desc) && !desc.contains("trimming") && !desc.contains("trim kit"))
            ) -> {
                when {
                    desc.contains("baseboard") -> {
                        val lf = if (item.unit == "lf") item.qty else 80.0
                        MaterialSpec("Primed MDF Baseboard Trim Molding", "lf", lf, 2.25)
                    }
                    desc.contains("threshold") || desc.contains("transition") -> {
                        MaterialSpec("Matching Doorway Transition T-Molding", "ea", 2.0, 19.95)
                    }
                    desc.contains("paint") -> {
                        MaterialSpec("1 Qt. Semi-Gloss Enamel Trim Paint", "can", 1.0, 24.50)
                    }
                    else -> {
                        MaterialSpec("1 in. x 2 in. x 8 ft. Primed Wood Board", "ea", 3.0, 7.81)
                    }
                }
            }

            // Fine Woodworking / Chessboards
            phase.contains("milling") || phase.contains("joinery") || desc.contains("hardwood") || desc.contains("walnut") || desc.contains("maple") || desc.contains("cherry") || desc.contains("chess") -> {
                when {
                    desc.contains("finish") || desc.contains("oil") || desc.contains("wax") -> {
                        MaterialSpec("Hand-Rubbed Tung Oil / Satin Hard-Wax Finish", "can", 1.0, 34.00)
                    }
                    desc.contains("sandpaper") || desc.contains("abrasive") || desc.contains("glue") -> {
                        MaterialSpec("Titebond III Waterproof Wood Glue & Multi-Grit Sandpaper Assortment", "lot", 1.0, 26.50)
                    }
                    desc.contains("buff") || desc.contains("felt") || desc.contains("feet") -> {
                        MaterialSpec("Non-Marring Recessed Felt Corner Pads", "pack", 1.0, 8.50)
                    }
                    else -> {
                        MaterialSpec("FAS Kiln-Dried Hardwood Lumber Stock (Walnut & Hard Maple)", "lot", 1.0, 115.00)
                    }
                }
            }

            // Log Cabin Repair
            phase.contains("log") || desc.contains("log") || desc.contains("chink") -> {
                when {
                    desc.contains("chink") -> {
                        MaterialSpec("Elastomeric Acrylic Log Chinking Sealant (5 Gal)", "pail", 1.0, 245.00)
                    }
                    desc.contains("backer rod") -> {
                        MaterialSpec("Closed-Cell Foam Backer Rod (100 ft roll)", "roll", 1.0, 32.00)
                    }
                    desc.contains("stain") || desc.contains("preservative") -> {
                        MaterialSpec("Penetrating Exterior Log Stain & UV Wood Preservative", "gal", 2.0, 75.00)
                    }
                    else -> {
                        MaterialSpec("Replacement Timber Stock / Dutchman Half-Logs & Structural Screws", "lot", 1.0, 160.00)
                    }
                }
            }

            // Automotive
            trade.contains("mechanic") || phase.contains("diagnostics") || phase.contains("mechanical") || phase.contains("component_installation") -> {
                when {
                    desc.contains("fluid") || desc.contains("lubricant") -> {
                        MaterialSpec("Manufacturer Specification Fluids & Lubricants", "lot", 1.0, 48.00)
                    }
                    desc.contains("clean") || desc.contains("disposal") -> {
                        MaterialSpec("Shop Supplies, Gaskets & Environmental Disposal Fee", "lot", 1.0, 25.00)
                    }
                    else -> {
                        MaterialSpec("Replacement Mechanical Components / Hardware", "lot", 1.0, 185.00)
                    }
                }
            }

            // Hauling / Dump Runs (only for actual off-site disposal, never on-site dumping or generic labor)
            phase.contains("transport_disposal") || desc.contains("transfer station") || desc.contains("dump run") || desc.contains("dump fee") || desc.contains("haul") -> {
                if (isOnSiteDisposal) {
                    MaterialSpec("", "", 0.0, 0.0)
                } else if (desc.contains("tarp") || desc.contains("strap")) {
                    MaterialSpec("", "", 0.0, 0.0)
                } else {
                    MaterialSpec("Municipal Transfer Station Disposal & Dump Fee", "lot", 1.0, 125.00)
                }
            }



            // Framing / Structural Timber
            phase == Phases.FRAMING || phase.contains("framing") || phase.contains("structural") || phase.contains("timber") ||
                desc.contains("ledger") || desc.contains("beam") || desc.contains("rafter") || desc.contains("sheath") || desc.contains("osb") || desc.contains("joist") || desc.contains("stud") -> {
                when {
                    desc.contains("sheath") || desc.contains("osb") -> {
                        val sheets = Math.ceil(item.qty / 32.0).coerceAtLeast(2.0)
                        if (desc.contains("wall") || desc.contains("7/16")) {
                            MaterialSpec("7/16 in. x 4 ft. x 8 ft. OSB Wall Sheathing", "sheet", sheets, 18.50)
                        } else {
                            MaterialSpec("5/8 in. x 4 ft. x 8 ft. Rated OSB Roof Sheathing", "sheet", sheets, 30.51)
                        }
                    }
                    desc.contains("rafter") -> {
                        val len = if (contextLower.contains("8 ft out") || contextLower.contains("8 feet out") || contextLower.contains("8' out")) 10 else 8
                        MaterialSpec("2x8 ${len}ft Lumber", "ea", item.qty.coerceAtLeast(1.0), 9.32)
                    }
                    desc.contains("beam") -> {
                        val plies = PlyParser.pliesOrDefault(contextBrief + " " + item.description, "beam", default = 1)
                        val runs = if (item.unit == "lf") Math.ceil(item.qty / 10.0).coerceAtLeast(1.0) else item.qty.coerceAtLeast(1.0)
                        val totalBoards = (runs * plies).coerceAtLeast(plies.toDouble())
                        MaterialSpec("2x8 10ft Lumber", "ea", totalBoards, 18.24)
                    }
                    desc.contains("ledger") -> {
                        val runs = if (item.unit == "lf") Math.ceil(item.qty / 10.0).coerceAtLeast(1.0) else item.qty.coerceAtLeast(1.0)
                        MaterialSpec("2x8 10ft Lumber", "ea", runs, 26.27)
                    }
                    desc.contains("hanger") -> MaterialSpec("2x8 Face-Mount Galvanized Rafter Hangers", "ea", item.qty.coerceAtLeast(1.0), 5.25)
                    desc.contains("flashing") -> MaterialSpec("10 ft. Galvanized Metal Z-Flashing", "ea", 1.0, 32.02)
                    desc.contains("stud") || desc.contains("2x4") -> MaterialSpec("2 in. x 4 in. x 8 ft. Prime Wood Stud", "ea", item.qty.coerceAtLeast(1.0), 7.31)
                    desc.contains("niche") -> MaterialSpec("Recessed shampoo niche framing lumber", item.unit.ifBlank { "ea" }, item.qty.coerceAtLeast(1.0), 32.50)
                    desc.contains("backing") -> MaterialSpec("Framing lumber and backing materials", item.unit.ifBlank { "ea" }, item.qty.coerceAtLeast(1.0), 32.50)
                    else -> MaterialSpec("Framing materials & lumber", item.unit.ifBlank { "lot" }, item.qty.coerceAtLeast(1.0), 45.00)
                }
            }

            // Plumbing
            phase == Phases.PLUMBING || phase.contains("plumb") -> {
                val isReused = desc.contains("reuse") || desc.contains("keep") || desc.contains("existing") || desc.contains("salvage")
                when {
                    isReused && (desc.contains("valve") || desc.contains("supply")) -> MaterialSpec("Existing shower mixing valve & supply lines (reused)", "ea", 1.0, 0.0)
                    desc.contains("drain") -> MaterialSpec("2 in. PVC DWV Drain Pipe and Fittings Assortment", "lot", 1.0, 49.20)
                    desc.contains("valve") -> MaterialSpec("Pressure-balanced shower mixing valve rough body & PEX fittings", "ea", 1.0, 125.00)
                    desc.contains("trim kit") || desc.contains("head") -> MaterialSpec("Shower trim kit, faceplate, and shower head", "ea", 1.0, 85.00)
                    else -> MaterialSpec("Plumbing supplies, PEX tubing, and brass fittings", "lot", 1.0, 35.00)
                }
            }

            // Drywall
            phase == Phases.DRYWALL || phase.contains("drywall") || phase.contains("sheetrock") -> {
                when {
                    desc.contains("backer") || desc.contains("greenboard") || desc.contains("cement") || desc.contains("shower") || desc.contains("tub") -> {
                        val sheets = Math.ceil(item.qty / 32.0).coerceAtLeast(1.0)
                        MaterialSpec("1/2 in. cement backer board sheets (3x5 ft)", "sheet", sheets, 18.50)
                    }
                    desc.contains("waterproof") || desc.contains("redgard") -> MaterialSpec("Liquid waterproofing membrane (1 gal)", "gal", 1.0, 68.00)
                    desc.contains("tape") || desc.contains("mesh") -> MaterialSpec("Self-Adhesive Fiberglass Mesh Drywall Joint Tape", "roll", 1.0, 18.95)
                    desc.contains("compound") || desc.contains("mud") -> MaterialSpec("Ready-to-Use All-Purpose Joint Compound", "tub", 1.0, 25.18)
                    else -> {
                        val sheets = if (item.unit.equals("sheet", ignoreCase = true) || item.unit.equals("sheets", ignoreCase = true)) item.qty.coerceAtLeast(1.0) else Math.ceil(item.qty / 32.0).coerceAtLeast(1.0)
                        MaterialSpec("1/2\" Drywall Panel", "sheet", sheets, 22.00)
                    }
                }
            }

            // Fixtures / Shower / Enclosure (explicit fixtures or shower/enclosure phases)
            phase == Phases.FIXTURES || phase.contains("fixture") || phase.contains("shower") || phase.contains("enclosure") -> {
                when {
                    desc.contains("shower") || Regex("""\b(shower\s*stall|shower\s*unit|shower\s*pan)\b""", RegexOption.IGNORE_CASE).containsMatchIn(desc) -> {
                        MaterialSpec("Walk-in shower stall enclosure unit", "ea", 1.0, 450.00)
                    }
                    desc.contains("tub") || desc.contains("bathtub") -> {
                        MaterialSpec("Bathtub unit & drain assembly", "ea", 1.0, 380.00)
                    }
                    desc.contains("tile") -> {
                        MaterialSpec("Wall tile, polymer-modified thin-set mortar & grout", "lot", 1.0, 185.00)
                    }
                    desc.contains("vanity") || desc.contains("sink") -> {
                        MaterialSpec("Bathroom vanity cabinet and faucet assembly", "ea", 1.0, 320.00)
                    }
                    desc.contains("toilet") -> {
                        MaterialSpec("Two-piece high-efficiency toilet and wax ring kit", "ea", 1.0, 195.00)
                    }
                    else -> {
                        MaterialSpec("Fixture mounting hardware and silicone sealant", "lot", 1.0, 24.50)
                    }
                }
            }

            // Paint
            phase == Phases.PAINT || phase.contains("paint") -> {
                val gals = Math.ceil(item.qty / 350.0).coerceAtLeast(1.0)
                if (desc.contains("primer") || desc.contains("sealer")) {
                    MaterialSpec("1 Gal. Interior Water-Based Primer-Sealer", "gal", gals, 30.18)
                } else {
                    MaterialSpec("1 Gal. Interior Satin Acrylic Latex Paint", "gal", gals, 44.18)
                }
            }

            // Exterior Siding & Cladding
            phase == Phases.SIDING || phase.contains("siding") || desc.contains("siding") || desc.contains("clapboard") || desc.contains("hardie") || desc.contains("housewrap") || desc.contains("tyvek") -> {
                when {
                    desc.contains("housewrap") || desc.contains("tyvek") || desc.contains("weather barrier") -> {
                        val rolls = if (item.unit.equals("sqft", ignoreCase = true)) Math.ceil(item.qty / 900.0).coerceAtLeast(1.0) else item.qty.coerceAtLeast(1.0)
                        MaterialSpec("Weather-Resistant Housewrap Barrier (9 ft x 100 ft roll)", "roll", rolls, 135.00)
                    }
                    desc.contains("fastener") || desc.contains("nail") -> {
                        MaterialSpec("Galvanized Siding Fasteners / Nails (box)", "box", item.qty.coerceAtLeast(1.0), 65.00)
                    }
                    desc.contains("starter") || desc.contains("j-channel") || desc.contains("j channel") || desc.contains("corner") || desc.contains("fascia") || desc.contains("soffit") -> {
                        val lf = if (item.unit.equals("lf", ignoreCase = true)) item.qty.coerceAtLeast(1.0) else 80.0
                        MaterialSpec("Exterior Siding Trim / J-Channel / Starter Strip", "lf", lf, 2.25)
                    }
                    else -> {
                        val squares = when {
                            item.unit.equals("sq", ignoreCase = true) || item.unit.equals("square", ignoreCase = true) -> item.qty.coerceAtLeast(1.0)
                            item.unit.equals("sqft", ignoreCase = true) -> Math.ceil(item.qty / 100.0).coerceAtLeast(1.0)
                            else -> 1.0
                        }
                        MaterialSpec("Exterior Siding Panels (100 sq ft / square)", "sq", squares, 145.00)
                    }
                }
            }

            // Windows & Doors (never match shower doors or hardware-only tasks as a whole pre-hung door unit)
            !desc.contains("shower door") && !desc.contains("glass door") && !phase.contains("shower") && !phase.contains("enclosure") &&
                (phase == Phases.WINDOWS_DOORS || phase.contains("window") || phase.contains("door") || desc.contains("window") || desc.contains("door")) -> {
                when {
                    desc.contains("door") -> MaterialSpec("Pre-Hung Exterior / Interior Door Unit & Install Hardware", "ea", item.qty.coerceAtLeast(1.0), 285.00)
                    desc.contains("window") -> MaterialSpec("Vinyl Replacement Window Unit", "ea", item.qty.coerceAtLeast(1.0), 325.00)
                    desc.contains("trim") || desc.contains("casing") -> MaterialSpec("Window & Door Exterior Casing Trim Kit", "ea", item.qty.coerceAtLeast(1.0), 45.00)
                    else -> MaterialSpec("Window & Door Installation Hardware & Sealant", "lot", 1.0, 35.00)
                }
            }

            // Electrical
            phase == Phases.ELECTRICAL || phase.contains("electr") -> {
                when {
                    desc.contains("panel") || desc.contains("breaker") -> MaterialSpec("Main Breaker Panel & Circuit Breakers", "lot", 1.0, 285.00)
                    desc.contains("outlet") || desc.contains("receptacle") -> MaterialSpec("15A/20A Duplex Receptacles, Boxes & Wall Plates", "ea", item.qty.coerceAtLeast(1.0), 14.50)
                    desc.contains("switch") -> MaterialSpec("Single-Pole Rocker Switches, Boxes & Wall Plates", "ea", item.qty.coerceAtLeast(1.0), 12.50)
                    desc.contains("light") || desc.contains("fixture") -> MaterialSpec("Recessed / Surface Light Fixture & Junction Box", "ea", item.qty.coerceAtLeast(1.0), 42.00)
                    else -> MaterialSpec("12/2 NM-B Romex Cable, Boxes & Wire Connectors", "lot", 1.0, 85.00)
                }
            }

            // Roofing
            phase == Phases.ROOFING || phase.contains("roof") || desc.contains("shingle") -> {
                if (desc.contains("shingle")) {
                    MaterialSpec("Architectural Shingles", "lot", 1.0, 249.00)
                } else if (desc.contains("underlayment")) {
                    MaterialSpec("Synthetic Roofing Underlayment", "roll", 1.0, 60.00)
                } else {
                    MaterialSpec("Roofing Flashing and Gasketed Fasteners", "lot", 1.0, 46.00)
                }
            }

            // Cleanup
            phase == Phases.CLEANUP || phase.contains("cleanup") -> {
                if (isOnSiteDisposal || (isYardOrLandscapingTask && !desc.contains("bag"))) {
                    MaterialSpec("", "", 0.0, 0.0)
                } else {
                    MaterialSpec("Heavy-Duty 42-Gal. Contractor Trash Bags", "pack", 1.0, 33.17)
                }
            }

            // Universal graceful fallback: prefer brief-named primary over generic "Materials and supplies"
            else -> {
                val yardMaterialTerms = listOf("mulch", "topsoil", "soil", "seed", "sod", "fertilizer", "gravel", "stone", "paver", "fabric", "bag")
                val ctxLower = contextBrief.lowercase()
                if (isYardOrLandscapingTask && yardMaterialTerms.none { desc.contains(it) }) {
                    MaterialSpec("", "", 0.0, 0.0)
                } else if (item.unit.equals("sqft", ignoreCase = true) &&
                    (ctxLower.contains("lvp") || ctxLower.contains("vinyl plank") || ctxLower.contains("luxury vinyl")) &&
                    !desc.contains("demo") && !desc.contains("remove") && !desc.contains("prep") && !desc.contains("clean")
                ) {
                    MaterialSpec("LVP click-lock flooring", "sqft", item.qty.coerceAtLeast(1.0), 3.50)
                } else if (item.unit.equals("sqft", ignoreCase = true) &&
                    (ctxLower.contains("porcelain tile") || ctxLower.contains("ceramic tile") || ctxLower.contains("floor tile")) &&
                    !desc.contains("demo") && !desc.contains("remove") && !desc.contains("prep") && !desc.contains("clean")
                ) {
                    MaterialSpec("Porcelain / ceramic floor tile", "sqft", item.qty.coerceAtLeast(1.0), 4.50)
                } else {
                    when (item.unit.lowercase()) {
                        "sqft" -> MaterialSpec("Materials and supplies", "sqft", item.qty.coerceAtLeast(1.0), 3.50)
                        "lf" -> MaterialSpec("Materials and supplies", "lf", item.qty.coerceAtLeast(1.0), 3.00)
                        "ea" -> MaterialSpec("Hardware and components", "ea", item.qty.coerceAtLeast(1.0), 25.00)
                        else -> MaterialSpec("Incidentals allowance", "lot", 1.0, GENERIC_ALLOWANCE_CAP)
                    }
                }
            }
        }
    }

    suspend fun lookupCostBookPrice(
        productName: String,
        unit: String,
        costBookDao: CostBookDao,
        materialUnitCost: Double = 1.0
    ): Double? {
        val d = productName.lowercase()
        if (materialUnitCost == 0.0 ||
            d.contains("client supplied") || d.contains("supplied by client") || d.contains("client-supplied") ||
            d.contains("salvage") || d.contains("reinstall") || d.contains("reuse") || d.contains("keep existing")
        ) {
            return null
        }

        val keywords = productName.lowercase()
            .split(Regex("""[^a-z0-9]+"""))
            .filter { it.length >= 4 }

        for (kw in keywords) {
            val hit = try { costBookDao.findByName(kw) } catch (_: Throwable) { null }
            if (hit != null && hit.lastUnitCost > 0.0 && hit.unit.equals(unit, ignoreCase = true)) {
                return hit.lastUnitCost
            }
        }
        return null
    }

    suspend fun isCostBookMatch(
        productName: String,
        unit: String,
        costBookDao: CostBookDao,
        materialUnitCost: Double = 1.0
    ): Boolean {
        val d = productName.lowercase()
        if (materialUnitCost == 0.0 ||
            d.contains("client supplied") || d.contains("supplied by client") || d.contains("client-supplied") ||
            d.contains("salvage") || d.contains("reinstall") || d.contains("reuse") || d.contains("keep existing")
        ) {
            return false
        }

        val keywords = productName.lowercase()
            .split(Regex("""[^a-z0-9]+"""))
            .filter { it.length >= 4 }

        for (kw in keywords) {
            val hit = try { costBookDao.findByName(kw) } catch (_: Throwable) { null }
            if (hit != null && hit.lastUnitCost > 0.0 && hit.unit.equals(unit, ignoreCase = true)) {
                return true
            }
        }
        return false
    }
}
