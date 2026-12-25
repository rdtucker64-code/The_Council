package com.dmgallery.campfire.estimator

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * CLARIFYING QUESTIONS
 * ─────────────────────────────────────────────────────────────────────────────
 * The job of this module is to catch what you forget, not to make you fill in a
 * form. A fixed list of measurement fields can only ask about things whoever wrote
 * the form thought of. Questions derived from *this* job's scope can ask about the
 * things that actually get missed on it.
 *
 * THREE-LAYER DESIGN — same rule as everywhere else in this feature:
 *
 *   1. DETERMINISTIC SCAFFOLD
 *      `DeterministicScope` decides which trades are even in play. Each trade has a
 *      known set of questions that change its price. That set is the floor: it
 *      works with no model at all, and it guarantees the estimator never skips the
 *      "are permits required" class of question.
 *
 *   2. MODEL PHRASING + JOB-SPECIFIC EXTRAS
 *      One LLM pass takes the scaffolding plus the brief and rewrites it into
 *      human questions, adds job-specific ones ("the barn wall is 2x4 framed — can
 *      it carry a ledger?"), and attaches follow-ups.
 *
 *   3. DETERMINISTIC EVALUATION
 *      Follow-ups are expressed as `showIf` conditions over earlier answers and
 *      evaluated in code. No second model call per answer: instant, offline, and
 *      predictable. Answering "yes, baseboard" reveals "paint baseboard?" without
 *      another round trip.
 *
 * The model may only ever emit the schema below. Anything malformed is dropped, and
 * if generation fails entirely the scaffold still renders.
 */

// ─── Model ───────────────────────────────────────────────────────────────────

enum class QuestionKind {
    /** Yes/no that adds or removes a trade. */
    SCOPE,
    /** Captures a number for a known takeoff key. */
    MEASUREMENT,
    /** A choice between materials/methods that changes cost. */
    CHOICE,
    /** Explicit yes/no question. */
    YES_NO,
    /** Explicit numeric entry with optional unit presets. */
    NUMERIC,
    /** Explicit L x W (x H) dimension entry. */
    DIMENSIONS,
    /** Open-ended free-text answer (no fake multiple-choice options). */
    FREE_TEXT
}

data class QuestionOption(
    /** Stable token used for showIf matching and effects. */
    val value: String,
    val label: String,
    /** For MEASUREMENT questions, the number this option stands for. */
    val numeric: Double? = null,
    /** Tokens: "phase:framing" to force a trade in, "exclude:roofing" to drop one. */
    val implies: List<String> = emptyList(),
    /** Recommended by AI / industry standard, rendered with yellow star ⭐ */
    val isRecommended: Boolean = false
)

data class ShowIf(
    /** This question appears only when [questionId] was answered with one of [values]. */
    val questionId: String,
    val values: List<String>
)

data class Question(
    val id: String,
    val prompt: String,
    /** One line of why it's being asked — keeps the flow from feeling like a quiz. */
    val help: String = "",
    val kind: QuestionKind = QuestionKind.CHOICE,
    val options: List<QuestionOption> = emptyList(),
    val allowCustom: Boolean = true,
    /** TakeoffKey this fills, for MEASUREMENT questions. */
    val targetKey: String? = null,
    val showIf: ShowIf? = null,
    /** True when the estimator can't price without it. Shown with an emphasis. */
    val important: Boolean = false,
    val fromModel: Boolean = false,
    val emoji: String = "❓",
    val recommendedValue: String? = null,
    val slot: String? = null,
    val itemKey: String? = null,
    val field: String? = null,
    /** Structured fact key this question binds to (e.g. "wall.stud_spacing_in"). */
    val bindsTo: String? = null
)

/** An answer is either a chosen option value or free text. */
data class Answer(val value: String, val custom: String? = null)

data class QuestionSet(
    val questions: List<Question>,
    val intro: String = "",
    val fromModel: Boolean = false
)

// ─── Effects of answers ──────────────────────────────────────────────────────

data class AnswerEffects(
    /** Extra takeoff numbers captured from MEASUREMENT answers. */
    val takeoff: Map<String, Double> = emptyMap(),
    /** Trades the answers explicitly brought into scope. */
    val forcePhases: Set<String> = emptySet(),
    /** Trades the answers explicitly ruled out. */
    val excludePhases: Set<String> = emptySet(),
    /** Free-text answers, kept as notes on the project for later reference. */
    val notes: List<String> = emptyList(),
    /** Special toggles, e.g. "permit" = false. */
    val flags: Map<String, Boolean> = emptyMap(),
    /** Raw answer values or custom strings mapped by question id. */
    val raw: Map<String, String> = emptyMap(),
    val spec: JobSpec? = null
)

// ─── Engine ──────────────────────────────────────────────────────────────────

object QuestionEngine {

    private const val MAX_QUESTIONS = 24

    /**
     * Mandatory items retained in the fixed scaffold:
     *   - duration (expected timeline)
     *   - permit (pulled permits & fees)
     *   - contingency (buffer percentage)
     *   - scope_include (materials + labor vs labor only vs material only)
     * All job-specific technical trade questions are generated from the model's draft gaps.
     */
    fun mandatoryScaffold(brief: String = "", spec: JobSpec = JobSpec()): List<Question> {
        val out = mutableListOf<Question>()
        val rawText = (if (spec.raw.isNotBlank()) spec.raw else brief).lowercase()

        // 1. q_scope_include
        val hasScopeFact = listOf("material and labor", "material & labor", "labor and material", "labor & material", "turnkey", "materials only", "material only", "labor only", "labour only", "install only").any { rawText.contains(it) }
        if (!hasScopeFact) {
            out += yesNo(
                id = "q_scope_include",
                prompt = "What do you want to include in the estimate?",
                help = "Choose whether you're pricing materials, labor, or a complete turnkey quote.",
                emoji = "🧾",
                options = listOf(
                    QuestionOption("both", "Both material and labor cost", isRecommended = true),
                    QuestionOption("mat_only", "Only material cost", implies = listOf("flag:material_only=on")),
                    QuestionOption("lab_only", "Only labor cost", implies = listOf("flag:labor_only=on"))
                ),
                important = true,
                slot = "job.scope_include"
            )
        }

        // 2. q_duration
        val hasDurationFact = Regex("""\b\d+\s*(?:day|days|week|weeks|month|months|hour|hours|hr|hrs)\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawText) ||
            listOf("timeline", "duration", "timeframe", "schedule").any { rawText.contains(it) }
        if (!hasDurationFact) {
            out += yesNo(
                id = "q_duration",
                prompt = "How long do you expect this project to take to complete, including any idle time?",
                help = "Establishes site supervision, mobilization and equipment rental timeframe.",
                emoji = "⏱️",
                options = listOf(
                    QuestionOption("dur_1d", "1 day", numeric = 1.0),
                    QuestionOption("dur_2d", "2 days", isRecommended = true, numeric = 2.0),
                    QuestionOption("dur_3d", "3 days", numeric = 3.0),
                    QuestionOption("dur_4d", "4 days", numeric = 4.0),
                    QuestionOption("dur_5d", "5 days", numeric = 5.0),
                    QuestionOption("dur_1w", "+1 week", numeric = 7.0)
                ),
                important = true,
                slot = "job.duration"
            )
        }

        // 3. q_permit
        val hasPermitFact = rawText.contains("permit")
        if (!hasPermitFact) {
            out += yesNo(
                id = "q_permit",
                prompt = "Are permits required for this work?",
                help = "A pulled permit adds a fee and inspection time.",
                emoji = "📜",
                options = listOf(
                    QuestionOption("permit_yes", "Yes, permit required", isRecommended = true, implies = listOf("flag:permit=on")),
                    QuestionOption("permit_no", "No permit needed", implies = listOf("flag:permit=off", "flag:permit_off=on")),
                    QuestionOption("permit_unknown", "Not sure — decide later (no fee added yet)", implies = listOf("flag:permit_unknown=on"))
                ),
                important = true,
                slot = "admin.permit"
            )
        }

        // 4. q_contingency
        val hasContingencyFact = rawText.contains("contingency") || rawText.contains("buffer")
        if (!hasContingencyFact) {
            out += yesNo(
                id = "q_contingency",
                prompt = "Include a contingency buffer for unknowns?",
                help = "On older buildings something always turns up behind the wall.",
                emoji = "🛡️",
                options = listOf(
                    QuestionOption("cont_0", "None"),
                    QuestionOption("cont_5", "5%", isRecommended = true, numeric = 0.05),
                    QuestionOption("cont_10", "10%", numeric = 0.10),
                    QuestionOption("cont_15", "15% — expect surprises", numeric = 0.15)
                ),
                slot = "admin.contingency"
            )
        }

        return out.filterNot { isSlotFilled(it.slot, spec) }
    }

    /**
     * The deterministic scaffold: one or two questions per trade that
     * `DeterministicScope` believes is in play.
     *
     * These exist so the flow is useful without the model, and so the model has a
     * concrete list to rephrase rather than a blank page to invent from.
     */
    fun scaffoldFor(phases: Collection<String>, brief: String = "", spec: JobSpec = JobSpec()): List<Question> {
        val out = mutableListOf<Question>()
        val wanted = phases.toSet()
        val briefLower = brief.lowercase()
        val isExteriorStructure = briefLower.contains("lean") ||
            briefLower.contains("deck") ||
            briefLower.contains("carport") ||
            briefLower.contains("shed roof") ||
            briefLower.contains("porch") ||
            briefLower.contains("post and beam") ||
            briefLower.contains("timber") ||
            briefLower.contains("patio cover") ||
            briefLower.contains("gazebo")

        val rawText = (if (spec.raw.isNotBlank()) spec.raw else brief).lowercase()

        // 1. q_scope_include (skip if fact in raw)
        val hasScopeFact = listOf("material and labor", "material & labor", "labor and material", "labor & material", "turnkey", "materials only", "material only", "labor only", "labour only", "install only").any { rawText.contains(it) }
        if (!hasScopeFact) {
            out += yesNo(
                id = "q_scope_include",
                prompt = "What do you want to include in the estimate?",
                help = "Choose whether you're pricing materials, labor, or a complete turnkey quote.",
                emoji = "🧾",
                options = listOf(
                    QuestionOption("both", "Both material and labor cost", isRecommended = true),
                    QuestionOption("mat_only", "Only material cost", implies = listOf("flag:material_only=on")),
                    QuestionOption("lab_only", "Only labor cost", implies = listOf("flag:labor_only=on"))
                ),
                important = true,
                slot = "job.scope_include"
            )
        }

        // 2. q_tools_equipment (skip if fact in raw)
        val hasToolsFact = listOf("tool", "equipment", "scaffold", "lift", "compressor").any { rawText.contains(it) }
        if (!hasToolsFact) {
            out += yesNo(
                id = "q_tools_equipment",
                prompt = "Do you want to include tool and equipment rental or purchase in the estimate?",
                help = "Scaffolding, lifts, compressors, or specialized equipment.",
                emoji = "🛠️",
                options = listOf(
                    QuestionOption("tool_rent", "Include tool and equipment rental", isRecommended = true, implies = listOf("flag:equipment_rental=on")),
                    QuestionOption("tool_buy", "Include tool and equipment purchase"),
                    QuestionOption("tool_none", "Do not include tools or equipment")
                ),
                slot = "job.tools_equipment"
            )
        }

        // 3. q_duration (skip if fact in raw)
        val hasDurationFact = Regex("""\b\d+\s*(?:day|days|week|weeks|month|months|hour|hours|hr|hrs)\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawText) ||
            listOf("timeline", "duration", "timeframe", "schedule").any { rawText.contains(it) }
        if (!hasDurationFact) {
            out += yesNo(
                id = "q_duration",
                prompt = "How long do you expect this project to take to complete, including any idle time?",
                help = "Establishes site supervision, mobilization and equipment rental timeframe.",
                emoji = "⏱️",
                options = listOf(
                    QuestionOption("dur_1d", "1 day", numeric = 1.0),
                    QuestionOption("dur_2d", "2 days", isRecommended = true, numeric = 2.0),
                    QuestionOption("dur_3d", "3 days", numeric = 3.0),
                    QuestionOption("dur_4d", "4 days", numeric = 4.0),
                    QuestionOption("dur_5d", "5 days", numeric = 5.0),
                    QuestionOption("dur_1w", "+1 week", numeric = 7.0)
                ),
                important = true,
                slot = "job.duration"
            )
        }

        // 4. q_permit (skip if fact in raw)
        val hasPermitFact = rawText.contains("permit")
        if (!hasPermitFact) {
            out += yesNo(
                id = "q_permit",
                prompt = "Are permits required for this work?",
                help = "A pulled permit adds a fee and inspection time.",
                emoji = "📜",
                options = listOf(
                    QuestionOption("permit_yes", "Yes, permit required", isRecommended = true, implies = listOf("flag:permit=on")),
                    QuestionOption("permit_no", "No permit needed", implies = listOf("flag:permit=off", "flag:permit_off=on")),
                    QuestionOption("permit_unknown", "Not sure — decide later (no fee added yet)", implies = listOf("flag:permit_unknown=on"))
                ),
                important = true,
                slot = "admin.permit"
            )
        }

        // 5. q_contingency (skip if fact in raw)
        val hasContingencyFact = rawText.contains("contingency") || rawText.contains("buffer")
        if (!hasContingencyFact) {
            out += yesNo(
                id = "q_contingency",
                prompt = "Include a contingency buffer for unknowns?",
                help = "On older buildings something always turns up behind the wall.",
                emoji = "🛡️",
                options = listOf(
                    QuestionOption("cont_0", "None"),
                    QuestionOption("cont_5", "5%", isRecommended = true, numeric = 0.05),
                    QuestionOption("cont_10", "10%", numeric = 0.10),
                    QuestionOption("cont_15", "15% — expect surprises", numeric = 0.15)
                ),
                slot = "admin.contingency"
            )
        }

        // 6. q_flooring_companions (when FLOORING in wanted or flooring mentioned)
        if (Phases.FLOORING in wanted || briefLower.contains("floor") || briefLower.contains("lvp") || briefLower.contains("tile") || briefLower.contains("carpet")) {
            out += Question(
                id = "q_flooring_companions",
                prompt = "Who is supplying flooring companions (underlayment & transitions)?",
                help = "Determines whether underlayment and transition moldings are charged or $0 client-supplied.",
                kind = QuestionKind.CHOICE,
                emoji = "🪵",
                options = listOf(
                    QuestionOption("flooring_comp_contractor", "Contractor supplies underlayment & transitions", isRecommended = true),
                    QuestionOption("flooring_comp_client", "Client / homeowner supplies underlayment & transitions")
                ),
                important = true,
                slot = "flooring.companions"
            )
        }

        // 6. q_dumpster (when DEMO or SITEPREP in wanted, or demo/remodel/convert mentioned)
        if (Phases.DEMO in wanted || Phases.SITEPREP in wanted ||
            briefLower.contains("demo") || briefLower.contains("convert") ||
            briefLower.contains("replace") || briefLower.contains("tub") || briefLower.contains("shower")
        ) {
            out += yesNo(
                id = "q_dumpster",
                prompt = "Will you need a dumpster on site?",
                help = "Adds disposal and haul-off.",
                emoji = "🗑️",
                options = listOf(
                    QuestionOption("dump_no", "No dumpster needed — homeowner or local haul-off", isRecommended = true, implies = listOf("flag:no_dumpster=on")),
                    QuestionOption("dump_yes", "Yes, include dumpster rental", implies = listOf("phase:demo", "flag:dumpster_rental=on")),
                    QuestionOption("dump_unknown", "Not sure — allowance")
                )
            )
        }

        // 7. Bathroom / Wet Area Scope Group
        val isBathroomOrShower = briefLower.contains("shower") ||
            briefLower.contains("bath") ||
            briefLower.contains("tub")
        val isShowerSpecific = briefLower.contains("shower") || spec.item("shower.unit") != null

        if (isBathroomOrShower) {
            out += yesNo(
                id = "q_demo_extent",
                prompt = "What is the extent of demolition?",
                help = "Tear out to bare studs or surface removal only.",
                emoji = "🔨",
                options = listOf(
                    QuestionOption("demo_studs", "Tear out to bare studs", isRecommended = true),
                    QuestionOption("demo_surface", "Surface removal only"),
                    QuestionOption("demo_partial", "Partial / spot repair")
                ),
                important = true
            )

            if (isShowerSpecific) {
                out += yesNo(
                    id = "q_shower_type",
                    prompt = "What type of shower unit is to be installed?",
                    help = "Prefab composite fiberglass stall vs custom tile surround.",
                    emoji = "🚿",
                    options = listOf(
                        QuestionOption("shower_prefab", "Prefabricated composite shower stall", isRecommended = true),
                        QuestionOption("shower_tile", "Custom tile shower with waterproofing"),
                        QuestionOption("shower_tub_combo", "Tub and shower surround combo")
                    ),
                    important = true,
                    slot = "shower.unit.type"
                )
            }

            out += yesNo(
                id = "q_fixtures_supply",
                prompt = "Who supplies the primary fixture unit?",
                help = "Determines whether fixture material cost is billed or labor-only.",
                emoji = "📦",
                options = listOf(
                    QuestionOption("fix_contractor", "Contractor supplies fixture", isRecommended = true),
                    QuestionOption("fix_customer_supplied", "Customer / homeowner supplies fixture", implies = listOf("flag:customer_supplied_fixtures=on", "flag:homeowner_supplies_shower=on"))
                ),
                important = true,
                slot = "shower.supplier"
            )

            if (isShowerSpecific) {
                out += yesNo(
                    id = "q_shower_plumbing",
                    prompt = "What plumbing work is required for the shower?",
                    help = "New rough-in valve, keep existing valve, or drain relocation.",
                    emoji = "🚰",
                    options = listOf(
                        QuestionOption("plumb_new_valve", "New pressure-balanced mixing valve & rough-in", isRecommended = true),
                        QuestionOption("plumb_trim_only", "Keep existing valve — trim kit / head only", implies = listOf("flag:keep_valve=on")),
                        QuestionOption("plumb_relocate", "Relocate drain location in floor", implies = listOf("flag:drain_relocate=on"))
                    ),
                    important = true,
                    slot = "shower.plumbing"
                )
            }

            out += yesNo(
                id = "q_backer_board",
                prompt = "What substrate backer board will be used under the wet area?",
                help = "Cement board, waterproof foam board, or moisture-resistant greenboard.",
                emoji = "🧱",
                options = listOf(
                    QuestionOption("dw_cement", "1/2 in. Cement backer board (Durock/Wonderboard)", isRecommended = true),
                    QuestionOption("dw_green", "Moisture-resistant drywall / greenboard", implies = listOf("flag:substrate_greenboard=on")),
                    QuestionOption("dw_waterproof_foam", "Waterproof foam backer (Kerdi-Board/Wedi)", implies = listOf("flag:substrate_foam=on"))
                ),
                important = true,
                slot = "drywall.backer"
            )
        }

        // 8. Site protection
        val needsSitePrep = isBathroomOrShower || Phases.SITEPREP in wanted || Phases.DEMO in wanted ||
            briefLower.contains("interior") || briefLower.contains("remodel")
        if (needsSitePrep) {
            out += yesNo(
                id = "q_site_protection",
                prompt = "Include floor and dust containment protection?",
                help = "Neoprene runners and zippered containment barriers.",
                emoji = "🛡️",
                options = listOf(
                    QuestionOption("prot_yes", "Yes, include floor runners and dust barriers", isRecommended = true, implies = listOf("flag:floor_protection=on")),
                    QuestionOption("prot_no", "No protection needed")
                ),
                slot = "site.protection"
            )
        }

        // 9. Paint after drywall
        if (Phases.DRYWALL in wanted || Phases.PAINT in wanted || isBathroomOrShower) {
            out += yesNo(
                id = "q_paint_after_drywall",
                prompt = "Do you want to prime and paint repaired or newly boarded walls?",
                help = "Includes stain-blocking primer and finish latex paint.",
                emoji = "🎨",
                options = listOf(
                    QuestionOption("paint_yes", "Yes, prime and paint surfaces", isRecommended = true, implies = listOf("phase:paint")),
                    QuestionOption("paint_no", "No, paint will be done by homeowner / separate", implies = listOf("exclude:paint"))
                ),
                slot = "paint.walls.action"
            )
        }

        // 10. Measurement questions: Drywall sqft
        if (Phases.DRYWALL in wanted || isBathroomOrShower || briefLower.contains("drywall") || briefLower.contains("greenboard") || briefLower.contains("sheetrock") || briefLower.contains("patch")) {
            out += measurement(
                id = "q_drywall_sqft",
                prompt = "Wall area needing patch/new board (sq ft)",
                help = "Area of drywall or backer board to hang, tape, and finish.",
                targetKey = TakeoffKeys.DRYWALL_SQFT,
                emoji = "🧱",
                options = listOf(
                    QuestionOption("dw_60", "60 sq ft (standard alcove / small section)", numeric = 60.0, isRecommended = true),
                    QuestionOption("dw_100", "100 sq ft (tall walls or ceiling patch)", numeric = 100.0),
                    QuestionOption("dw_160", "160 sq ft (entire room / large patch)", numeric = 160.0)
                ),
                important = true,
                slot = "drywall.patch.sqft"
            )
        }

        // 11. Measurement questions: Paint sqft
        if (Phases.PAINT in wanted || isBathroomOrShower || briefLower.contains("paint") || briefLower.contains("repaint")) {
            out += measurement(
                id = "q_paint_sqft",
                prompt = "Area to repaint (sq ft)",
                help = "Wall and ceiling surface area receiving primer and finish coats.",
                targetKey = TakeoffKeys.PAINT_SQFT,
                emoji = "🎨",
                options = listOf(
                    QuestionOption("paint_80", "80 sq ft (patch / accent wall)", numeric = 80.0),
                    QuestionOption("paint_180", "180 sq ft (average room / wall area)", numeric = 180.0, isRecommended = true),
                    QuestionOption("paint_350", "350 sq ft (walls + ceiling + trim)", numeric = 350.0)
                ),
                important = true,
                slot = "paint.walls.sqft"
            )
        }

        // 12. Measurement questions: Room dimensions
        if (isBathroomOrShower || briefLower.contains("room")) {
            out += measurement(
                id = "q_room_length",
                prompt = "Room length (ft)",
                help = "Length of the room in feet.",
                targetKey = TakeoffKeys.ROOM_LENGTH_FT,
                emoji = "📏",
                options = listOf(
                    QuestionOption("len_8", "8 ft", numeric = 8.0, isRecommended = true),
                    QuestionOption("len_10", "10 ft", numeric = 10.0),
                    QuestionOption("len_12", "12 ft", numeric = 12.0),
                    QuestionOption("len_14", "14 ft", numeric = 14.0)
                ),
                slot = "room.length"
            )
            out += measurement(
                id = "q_room_width",
                prompt = "Room width (ft)",
                help = "Width of the room in feet.",
                targetKey = TakeoffKeys.ROOM_WIDTH_FT,
                emoji = "📏",
                options = listOf(
                    QuestionOption("wid_6", "6 ft", numeric = 6.0),
                    QuestionOption("wid_8", "8 ft", numeric = 8.0, isRecommended = true),
                    QuestionOption("wid_10", "10 ft", numeric = 10.0),
                    QuestionOption("wid_12", "12 ft", numeric = 12.0)
                ),
                slot = "room.width"
            )
        }

        // 7. Whole exterior-structure group only when isExteriorStructure
        if (isExteriorStructure) {
            out += yesNo(
                id = "q_dimensions",
                prompt = "What are the dimensions (projection x length) of the lean-to or framing?",
                help = "Distance extending out from the wall by width along the wall.",
                emoji = "📐",
                options = listOf(
                    QuestionOption("dim_6x10", "6 ft out × 10 ft wide (60 sq ft)", isRecommended = true, numeric = 60.0),
                    QuestionOption("dim_8x12", "8 ft out × 12 ft wide (96 sq ft)", numeric = 96.0),
                    QuestionOption("dim_10x12", "10 ft out × 12 ft wide (120 sq ft)", numeric = 120.0),
                    QuestionOption("dim_10x16", "10 ft out × 16 ft wide (160 sq ft)", numeric = 160.0),
                    QuestionOption("dim_12x16", "12 ft out × 16 ft wide (192 sq ft)", numeric = 192.0)
                ),
                important = true
            )
            out += yesNo(
                id = "q_fasteners",
                prompt = "What type of fasteners and hardware do you want for the connections?",
                help = "Galvanized connectors are essential for exterior weather resistance and code.",
                emoji = "🧰",
                options = listOf(
                    QuestionOption("hw_galvanized", "Galvanized hot-dip hardware and fasteners", isRecommended = true, implies = listOf("flag:hardware=galvanized")),
                    QuestionOption("hw_stainless", "Stainless steel hardware and fasteners", implies = listOf("flag:hardware=stainless")),
                    QuestionOption("hw_zinc", "Standard zinc-plated hardware and fasteners", implies = listOf("flag:hardware=zinc"))
                ),
                important = true
            )
            out += yesNo(
                id = "q_lumber_grade",
                prompt = "What grade of pressure-treated lumber do you want to use for the posts, beam, rafters, and ledger?",
                help = "Standard #2 ground-contact pressure-treated is code-approved for structural framing.",
                emoji = "🪵",
                options = listOf(
                    QuestionOption("lum_no2", "Standard #2 pressure-treated", isRecommended = true),
                    QuestionOption("lum_select", "Select structural pressure-treated"),
                    QuestionOption("lum_no1", "Kiln-dried #1 pressure-treated")
                )
            )
            out += yesNo(
                id = "q_ledger_connection",
                prompt = "How is the ledger connected to the barn wall?",
                help = "Heavy-duty 1/2\" x 5\" lag screws or through-bolts into solid framing.",
                emoji = "🪜",
                options = listOf(
                    QuestionOption("ledger_lags", "Lag screws into existing framing", isRecommended = true),
                    QuestionOption("ledger_through", "Through-bolts into existing framing"),
                    QuestionOption("ledger_masonry", "Ledger attached to masonry or concrete wall with anchors")
                )
            )
            out += yesNo(
                id = "q_ground_surface",
                prompt = "What is the ground surface condition under the deck blocks?",
                help = "Compacted crushed gravel base prevents settling under deck blocks.",
                emoji = "🕳️",
                options = listOf(
                    QuestionOption("gnd_gravel", "Level compacted soil or gravel", isRecommended = true, implies = listOf("flag:gravel_base=on")),
                    QuestionOption("gnd_sloped", "Sloped or uneven ground requiring grading"),
                    QuestionOption("gnd_pad", "Concrete or asphalt pad present")
                )
            )
            out += yesNo(
                id = "q_post_height",
                prompt = "What is the post height at the front (high side) of the lean-to?",
                help = "Determines post stock length and working headroom.",
                emoji = "📐",
                options = listOf(
                    QuestionOption("post_6ft", "6 feet", numeric = 6.0),
                    QuestionOption("post_7ft", "7 feet", isRecommended = true, numeric = 7.0),
                    QuestionOption("post_8ft", "8 feet", numeric = 8.0),
                    QuestionOption("post_9ft", "9 feet", numeric = 9.0),
                    QuestionOption("post_10ft", "10 feet", numeric = 10.0)
                )
            )
            out += yesNo(
                id = "q_sheathing",
                prompt = "Does the framing need sheathing, or is the structure open?",
                help = "Sheathing roughly doubles the framing material line.",
                emoji = "🪵",
                options = listOf(
                    QuestionOption("sheath_yes", "Sheathing required", isRecommended = true),
                    QuestionOption("sheath_no", "Open / exposed framing"),
                    QuestionOption("sheath_partial", "Some — walls only")
                ),
                important = true
            )
            out += yesNo(
                id = "q_roof_covering",
                prompt = "What type of roof covering is to be installed?",
                help = "Metal roofing or architectural asphalt shingles.",
                emoji = "🏠",
                options = listOf(
                    QuestionOption("roof_metal", "Corrugated metal roofing & synthetic underlayment", isRecommended = true),
                    QuestionOption("roof_shingle", "Architectural asphalt shingles & synthetic underlayment"),
                    QuestionOption("roof_poly", "Corrugated polycarbonate panels"),
                    QuestionOption("roof_none", "None — framing & sheathing only", implies = listOf("exclude:roofing"))
                )
            )
        }

        val filtered = out.filterNot { isSlotFilled(it.slot, spec) }
        return filtered.take(MAX_QUESTIONS)
    }

    private fun inferEmoji(prompt: String): String {
        val p = prompt.lowercase()
        return when {
            p.contains("include") || p.contains("estimate") || p.contains("cost") -> "🧾"
            p.contains("tool") || p.contains("equipment") || p.contains("rent") -> "🛠️"
            p.contains("how long") || p.contains("duration") || p.contains("timeline") || p.contains("time") -> "⏱️"
            p.contains("fastener") || p.contains("hardware") || p.contains("simpson") || p.contains("connector") -> "🧰"
            p.contains("lumber") || p.contains("wood") || p.contains("decking") || p.contains("rafter") || p.contains("sheathing") || p.contains("plywood") -> "🪵"
            p.contains("ledger") || p.contains("wall") || p.contains("attach") -> "🪜"
            p.contains("ground") || p.contains("soil") || p.contains("gravel") || p.contains("block") || p.contains("footing") -> "🕳️"
            p.contains("height") || p.contains("dimension") || p.contains("post") || p.contains("span") || p.contains("feet") -> "📐"
            p.contains("permit") -> "📜"
            p.contains("contingency") || p.contains("buffer") || p.contains("unknown") -> "🛡️"
            p.contains("roof") || p.contains("shingle") -> "🏠"
            p.contains("siding") || p.contains("wrap") -> "🏡"
            p.contains("paint") || p.contains("primer") -> "🎨"
            p.contains("drywall") || p.contains("sheetrock") -> "🧱"
            p.contains("trim") || p.contains("baseboard") || p.contains("door") -> "🚪"
            p.contains("electric") || p.contains("circuit") || p.contains("wire") -> "⚡"
            p.contains("plumb") || p.contains("pipe") || p.contains("drain") -> "🚰"
            p.contains("hvac") || p.contains("heat") || p.contains("air") -> "❄️"
            p.contains("insul") -> "🧊"
            p.contains("fixture") || p.contains("finish") -> "🚿"
            p.contains("demo") || p.contains("tear") -> "🔨"
            p.contains("dump") || p.contains("trash") -> "🗑️"
            else -> "❓"
        }
    }

    private fun yesNo(
        id: String,
        prompt: String,
        help: String,
        options: List<QuestionOption>,
        showIf: ShowIf? = null,
        important: Boolean = false,
        emoji: String = "",
        slot: String? = null
    ) = Question(
        id = id,
        prompt = prompt,
        help = help,
        kind = QuestionKind.CHOICE,
        options = options,
        showIf = showIf,
        important = important,
        emoji = emoji.ifBlank { inferEmoji(prompt) },
        slot = slot
    )

    private fun measurement(
        id: String,
        prompt: String,
        help: String,
        targetKey: String,
        options: List<QuestionOption>,
        showIf: ShowIf? = null,
        important: Boolean = false,
        emoji: String = "",
        slot: String? = null
    ) = Question(
        id = id,
        prompt = prompt,
        help = help,
        kind = QuestionKind.MEASUREMENT,
        targetKey = targetKey,
        options = options,
        showIf = showIf,
        important = important,
        emoji = emoji.ifBlank { inferEmoji(prompt) },
        slot = slot
    )

    fun isSlotFilled(slot: String?, spec: JobSpec): Boolean {
        if (slot == null) return false
        return when (slot) {
            "shower.supplier" -> spec.item("shower.unit")?.let { it.supplier != Supplier.UNKNOWN } == true
            "shower.unit.type", "shower.unit.action" -> spec.item("shower.unit")?.action != null
            "shower.valve.action" -> spec.item("shower.valve")?.action != null
            "shower.drain.action" -> spec.item("shower.drain")?.let {
                it.action != null || it.note.contains("relocate", ignoreCase = true)
            } == true
            "shower.plumbing" -> {
                val v = spec.item("shower.valve")
                val d = spec.item("shower.drain")
                (v != null && v.action != null) &&
                (d != null && (d.action != null || d.note.contains("relocate", ignoreCase = true)))
            }
            "drywall.patch.sqft" -> spec.item("drywall.patch")?.qty != null && (spec.item("drywall.patch")?.qty ?: 0.0) > 0.0
            "paint.walls.sqft" -> spec.item("paint.walls")?.qty != null && (spec.item("paint.walls")?.qty ?: 0.0) > 0.0
            "room.length" -> spec.roomLengthFt != null && spec.roomLengthFt > 0.0
            "room.width" -> spec.roomWidthFt != null && spec.roomWidthFt > 0.0
            "drywall.backer" -> spec.item("drywall.patch")?.action == WorkAction.KEEP
            "paint.walls.action" -> spec.item("paint.walls")?.action != null
            "disposal.dumpster" -> spec.exclusions.any { it.contains("dumpster", ignoreCase = true) || it.contains("dump", ignoreCase = true) }
            "site.protection" -> spec.item("site.protection")?.action != null
            else -> {
                val prefix = slot.substringBeforeLast(".")
                val suffix = slot.substringAfterLast(".")
                val item = spec.item(prefix) ?: return false
                when (suffix) {
                    "supplier" -> item.supplier != Supplier.UNKNOWN
                    "action" -> item.action != null
                    "sqft", "qty" -> item.qty != null && item.qty > 0.0
                    else -> false
                }
            }
        }
    }

    fun preApplySpec(spec: JobSpec): AnswerEffects {
        val flags = mutableMapOf<String, Boolean>()
        val takeoff = mutableMapOf<String, Double>()
        val force = mutableSetOf<String>()
        val exclude = mutableSetOf<String>()

        val shower = spec.item("shower.unit")
        if (shower?.supplier == Supplier.CLIENT) {
            flags["homeowner_supplies_shower"] = true
            flags["customer_supplied_fixtures"] = true
            force += Phases.FIXTURES
        }

        val valve = spec.item("shower.valve")
        if (valve?.action == WorkAction.KEEP) {
            flags["keep_valve"] = true
            flags["drain_relocate"] = false
            force += Phases.PLUMBING
        }

        val drain = spec.item("shower.drain")
        if (drain?.note?.contains("relocate", ignoreCase = true) == true ||
            (drain?.action == WorkAction.REPLACE && spec.raw.contains("relocat", ignoreCase = true))) {
            flags["drain_relocate"] = true
            force += Phases.PLUMBING
        }

        spec.roomLengthFt?.let { takeoff[TakeoffKeys.ROOM_LENGTH_FT] = it }
        spec.roomWidthFt?.let { takeoff[TakeoffKeys.ROOM_WIDTH_FT] = it }
        spec.ceilingFt?.let { takeoff[TakeoffKeys.ROOM_HEIGHT_FT] = it }

        spec.item("drywall.patch")?.qty?.let { takeoff[TakeoffKeys.DRYWALL_SQFT] = it }
        spec.item("paint.walls")?.qty?.let { takeoff[TakeoffKeys.PAINT_SQFT] = it }

        if (spec.exclusions.any { it.contains("dumpster", ignoreCase = true) || it.contains("dump", ignoreCase = true) }) {
            flags["no_dumpster"] = true
        }

        if (spec.raw.contains("metal roof", ignoreCase = true)) {
            flags["roof_metal"] = true
        }

        return AnswerEffects(
            takeoff = takeoff,
            forcePhases = force,
            excludePhases = exclude,
            flags = flags
        )
    }

    // ─── Visibility ──────────────────────────────────────────────────────────

    /**
     * Evaluates showIf conditions against current answers.
     *
     * Loops until stable because a follow-up can depend on another follow-up
     * ("paint baseboard?" → "latex or oil?"). Bounded to avoid a cycle in a
     * model-authored chain hanging the UI.
     */
    fun visibleQuestions(questions: List<Question>, answers: Map<String, Answer>): List<Question> {
        var changed = true
        var guard = 0
        val visible = mutableSetOf<String>()

        // A question with no condition is always visible.
        questions.filter { it.showIf == null }.forEach { visible += it.id }

        while (changed && guard < 10) {
            changed = false
            guard++
            questions.filter { it.showIf != null }.forEach { q ->
                if (q.id in visible) return@forEach
                val cond = q.showIf!!
                val a = answers[cond.questionId]
                if (a != null && cond.values.contains(a.value)) {
                    visible += q.id
                    changed = true
                }
            }
        }
        return questions.filter { it.id in visible }
    }

    // ─── Effects ─────────────────────────────────────────────────────────────

    fun apply(
        questions: List<Question>,
        answers: Map<String, Answer>,
        spec: JobSpec = JobSpec()
    ): AnswerEffects {
        val pre = preApplySpec(spec)
        val takeoff = pre.takeoff.toMutableMap()
        val force = pre.forcePhases.toMutableSet()
        val exclude = pre.excludePhases.toMutableSet()
        val notes = pre.notes.toMutableList()
        val flags = pre.flags.toMutableMap()
        val raw = answers.mapValues { it.value.custom?.ifBlank { it.value.value } ?: it.value.value }
        var currentSpec = spec
        var specModified = false

        visibleQuestions(questions, answers).forEach { q ->
            val a = answers[q.id] ?: return@forEach
            val opt = q.options.firstOrNull { it.value == a.value }

            if (q.itemKey != null && q.field != null) {
                val existing = currentSpec.item(q.itemKey)
                if (existing != null) {
                    val updated = when (q.field) {
                        "supplier" -> {
                            val ansStr = (a.custom ?: a.value).lowercase()
                            val supp = when {
                                ansStr.contains("client") || ansStr.contains("customer") || ansStr.contains("homeowner") -> Supplier.CLIENT
                                ansStr.contains("contractor") || ansStr.contains("we") -> Supplier.CONTRACTOR
                                else -> existing.supplier
                            }
                            existing.copy(supplier = supp, source = Source.ANSWER)
                        }
                        "action" -> {
                            val ansStr = (a.custom ?: a.value).lowercase()
                            val act = when {
                                ansStr.contains("replace") -> WorkAction.REPLACE
                                ansStr.contains("keep") || ansStr.contains("leave") || ansStr.contains("stay") -> WorkAction.KEEP
                                ansStr.contains("remove") || ansStr.contains("tear") -> WorkAction.REMOVE
                                ansStr.contains("new") -> WorkAction.NEW
                                ansStr.contains("repair") || ansStr.contains("fix") -> WorkAction.REPAIR
                                else -> existing.action
                            }
                            existing.copy(action = act, source = Source.ANSWER)
                        }
                        "qty" -> {
                            val num = opt?.numeric ?: a.custom?.let { txt ->
                                Regex("""\d+(?:\.\d+)?""").find(txt)?.value?.toDoubleOrNull()
                            } ?: run {
                                Regex("""\d+(?:\.\d+)?""").find(a.value)?.value?.toDoubleOrNull()
                            }
                            existing.copy(qty = num ?: existing.qty, source = Source.ANSWER)
                        }
                        else -> existing
                    }
                    currentSpec = currentSpec.withItem(updated)
                    specModified = true
                }
            }

            // Numeric / measurement / bindsTo answers
            val effectiveKey = q.targetKey ?: q.bindsTo?.let { BriefIntakeEngine.canonicalTakeoffKey(it) ?: it }
            if (effectiveKey != null && (q.kind == QuestionKind.MEASUREMENT || q.kind == QuestionKind.NUMERIC || q.bindsTo != null)) {
                val n = opt?.numeric ?: a.custom?.let { txt ->
                    Regex("""\d+(?:\.\d+)?""").find(txt)?.value?.toDoubleOrNull()
                } ?: run {
                    Regex("""\d+(?:\.\d+)?""").find(a.value)?.value?.toDoubleOrNull()
                }
                if (n != null && n > 0.0) {
                    takeoff[effectiveKey] = n
                    if (q.bindsTo != null && q.bindsTo != effectiveKey) {
                        takeoff[q.bindsTo] = n
                    }
                }
            }
            if (q.kind == QuestionKind.DIMENSIONS) {
                val dimText = (a.custom ?: opt?.label ?: a.value).lowercase()
                val m = Regex("""(\d+(?:\.\d+)?)\s*[xX×]\s*(\d+(?:\.\d+)?)(?:\s*[xX×]\s*(\d+(?:\.\d+)?))?""").find(dimText)
                if (m != null) {
                    val l = m.groupValues[1].toDoubleOrNull()
                    val w = m.groupValues[2].toDoubleOrNull()
                    val h = m.groupValues[3].toDoubleOrNull()
                    if (l != null && w != null && l > 0.0 && w > 0.0) {
                        takeoff["footprint.length_ft"] = l
                        takeoff["footprint.width_ft"] = w
                        takeoff[TakeoffKeys.PROJECT_SQFT] = Money.round(l * w)
                        takeoff[TakeoffKeys.WALL_LINEAR_FT] = Money.round(2.0 * (l + w))
                        if (h != null && h > 0.0) takeoff["wall.height_ft"] = h
                    }
                }
            }

            opt?.implies?.forEach { token ->
                when {
                    token.startsWith("phase:") -> force += token.removePrefix("phase:")
                    token.startsWith("exclude:") -> exclude += token.removePrefix("exclude:")
                    token.startsWith("flag:") -> {
                        val body = token.removePrefix("flag:")
                        val parts = body.split("=")
                        if (parts.size == 2) flags[parts[0]] = parts[1].equals("on", true) ||
                            parts[1].equals("true", true)
                    }
                }
            }

            // Keep free text as a note — it's usually the most useful sentence.
            a.custom?.takeIf { it.isNotBlank() }?.let { notes += "${q.prompt} → $it" }
            // Record notable non-default choices so scope decisions are explicable.
            if (opt != null && q.important && q.showIf == null) {
                notes += "${q.prompt} → ${opt.label}"
            }
            // Contingency captured as a canonical rate in takeoff[CONTINGENCY_PCT].
            if (q.id == "q_contingency" || q.targetKey == TakeoffKeys.CONTINGENCY_PCT) {
                val pct = opt?.numeric ?: a.custom?.let { txt ->
                    Regex("""(\d+(?:\.\d+)?)\s*%?""").find(txt)?.groupValues?.get(1)?.toDoubleOrNull()?.let { v ->
                        if (v > 1.0) v / 100.0 else v
                    }
                }
                if (pct != null && pct > 0.0) {
                    takeoff[TakeoffKeys.CONTINGENCY_PCT] = pct
                    flags["contingency_pct_${(pct * 100).toInt()}"] = true
                }
            }

            // Permit handling (unsure/unknown must NEVER set flags["permit"] = true)
            if (q.id == "q_permit" || q.prompt.contains("permit", ignoreCase = true)) {
                val ans = (a.custom ?: opt?.label ?: a.value).lowercase()
                when {
                    a.value == "permit_unknown" || ans.contains("not sure") || ans.contains("unsure") || ans.contains("unknown") || ans.contains("decide later") -> {
                        flags["permit_unknown"] = true
                        flags.remove("permit")
                    }
                    a.value == "permit_no" || ans.startsWith("no") || ans.contains("no permit") -> {
                        flags["permit"] = false
                        flags["permit_off"] = true
                    }
                    a.value == "permit_yes" || ans.startsWith("yes") || ans.contains("required") -> {
                        flags["permit"] = true
                    }
                }
            }

            // Duration handling regardless of question id (no silent 2.0 fallback on unparseable answers)
            val isDurationQ = q.id == "q_duration" ||
                q.targetKey == TakeoffKeys.DURATION_DAYS ||
                q.id.contains("duration", ignoreCase = true) ||
                q.prompt.contains("how many days", ignoreCase = true) ||
                q.prompt.contains("how long", ignoreCase = true)
            if (isDurationQ) {
                val parsedDays = opt?.numeric
                    ?: a.custom?.let { txt ->
                        ScopeGenerator.findExplicitDuration(txt)
                            ?: Regex("""(\d+(?:\.\d+)?)""").find(txt)?.groupValues?.get(1)?.toDoubleOrNull()
                    }
                    ?: ScopeGenerator.findExplicitDuration(a.value)
                    ?: Regex("""(\d+(?:\.\d+)?)""").find(a.value)?.groupValues?.get(1)?.toDoubleOrNull()
                if (parsedDays != null && parsedDays > 0.0) {
                    takeoff[TakeoffKeys.DURATION_DAYS] = parsedDays
                }
            }

            if (q.id == "q_scope_include") {
                when (a.value) {
                    "mat_only" -> flags["material_only"] = true
                    "lab_only" -> flags["labor_only"] = true
                    "both" -> flags["both_material_and_labor"] = true
                }
            }

            if (q.id == "q_tools_equipment") {
                if (a.value == "tool_rent" || a.custom?.contains("rent", ignoreCase = true) == true) {
                    flags["equipment_rental"] = true
                }
            }

            if (q.id == "q_dimensions") {
                var width = 10.0
                var projection = 6.0
                when (a.value) {
                    "dim_6x10" -> { width = 10.0; projection = 6.0 }
                    "dim_8x12" -> { width = 12.0; projection = 8.0 }
                    "dim_10x12" -> { width = 12.0; projection = 10.0 }
                    "dim_10x16" -> { width = 16.0; projection = 10.0 }
                    "dim_12x16" -> { width = 16.0; projection = 12.0 }
                    else -> {
                        val txt = a.custom ?: a.value
                        val m = Regex("""(\d+(?:\.\d+)?)\s*(?:'|ft)?\s*(?:[xX×*]|by)\s*(\d+(?:\.\d+)?)""").find(txt)
                        if (m != null) {
                            val v1 = m.groupValues[1].toDoubleOrNull() ?: 6.0
                            val v2 = m.groupValues[2].toDoubleOrNull() ?: 10.0
                            projection = minOf(v1, v2)
                            width = maxOf(v1, v2)
                        }
                    }
                }
                takeoff[TakeoffKeys.ROOM_LENGTH_FT] = width
                takeoff[TakeoffKeys.ROOM_WIDTH_FT] = projection
                val sqft = width * projection
                takeoff[TakeoffKeys.FLOOR_SQFT] = sqft
                takeoff[TakeoffKeys.DECK_SQFT] = sqft
                takeoff[TakeoffKeys.ROOF_SQFT] = sqft * 1.05
            }

            if (q.id == "q_fasteners") {
                flags[a.value] = true
                flags["hardware"] = true
                when (a.value) {
                    "hw_galvanized" -> flags["hardware_galvanized"] = true
                    "hw_stainless" -> flags["hardware_stainless"] = true
                    "hw_zinc" -> flags["hardware_zinc"] = true
                }
            }

            if (q.id == "q_lumber_grade") {
                flags[a.value] = true
                when (a.value) {
                    "lum_no2" -> flags["lum_no2"] = true
                    "lum_select" -> flags["lum_select"] = true
                    "lum_no1" -> flags["lum_no1"] = true
                }
            }

            if (q.id == "q_ledger_connection") {
                flags[a.value] = true
                when (a.value) {
                    "ledger_lags" -> flags["ledger_lags"] = true
                    "ledger_through" -> flags["ledger_through"] = true
                    "ledger_masonry" -> flags["ledger_masonry"] = true
                }
            }

            if (q.id == "q_ground_surface") {
                when (a.value) {
                    "gnd_gravel" -> flags["gravel_base"] = true
                    "gnd_sloped" -> {
                        flags["grading"] = true
                        flags["gravel_base"] = true
                    }
                    "gnd_pad" -> flags["concrete_pad"] = true
                }
            }

            if (q.id == "q_post_height") {
                val h = opt?.numeric ?: a.custom?.let { txt ->
                    Regex("""(\d+(?:\.\d+)?)""").find(txt)?.groupValues?.get(1)?.toDoubleOrNull()
                } ?: 8.0
                takeoff[TakeoffKeys.ROOM_HEIGHT_FT] = h
            }

            if (q.id == "q_roof_covering") {
                when (a.value) {
                    "roof_metal" -> flags["roof_metal"] = true
                    "roof_shingle" -> flags["roof_shingle"] = true
                    "roof_poly" -> flags["roof_poly"] = true
                    "roof_none" -> exclude += "roofing"
                }
            }

            if (q.id == "q_backer_board") {
                val ans = (a.custom ?: a.value).lowercase()
                when {
                    ans.contains("green") || ans.contains("drywall") || a.value == "dw_green" -> {
                        flags["substrate_drywall"] = true
                        flags["substrate_greenboard"] = true
                        flags["substrate_cement"] = false
                        force += Phases.DRYWALL
                    }
                    ans.contains("foam") || ans.contains("kerdi") || ans.contains("wedi") || a.value == "dw_waterproof_foam" -> {
                        flags["substrate_foam"] = true
                        flags["substrate_cement"] = false
                        force += Phases.DRYWALL
                    }
                    else -> {
                        flags["substrate_cement"] = true
                        force += Phases.DRYWALL
                    }
                }
            }

            val isGenericSupplierQ = q.id == "q_material_supplier" ||
                q.id.contains("supplier", ignoreCase = true) ||
                q.prompt.contains("who supplies", ignoreCase = true)
            if (isGenericSupplierQ && q.id != "q_fixtures_supply" && q.id != "q_shower_type") {
                val ans = (a.custom ?: opt?.label ?: a.value).lowercase()
                when {
                    a.value == "mat_mixed" || ans.contains("mixed") -> {
                        flags["mixed_material_supply"] = true
                        flags["client_supplies_materials"] = false
                    }
                    a.value == "mat_client" || ans.contains("client") || ans.contains("customer") || ans.contains("homeowner") || ans.contains("owner") -> {
                        flags["client_supplies_materials"] = true
                        flags["mixed_material_supply"] = false
                    }
                    a.value == "mat_contractor" || ans.contains("contractor") -> {
                        flags["contractor_supplies_materials"] = true
                        flags["client_supplies_materials"] = false
                        flags["mixed_material_supply"] = false
                    }
                }
            }

            if (q.id == "q_fixtures_supply" || q.id == "q_shower_type") {
                val ans = (a.custom ?: opt?.label ?: a.value).lowercase()
                if (ans.contains("customer") || ans.contains("homeowner") || ans.contains("client") || ans.contains("owner") ||
                    a.value == "fix_customer_supplied" || a.value == "fix_customer" || a.value == "fix_install") {
                    flags["customer_supplied_fixtures"] = true
                    flags["homeowner_supplies_shower"] = true
                    flags["client_supplies_fixtures"] = true
                } else {
                    flags["contractor_supplies_shower"] = true
                }
                force += Phases.FIXTURES
            }

            if (q.id == "q_shower_plumbing" || q.id == "q_plumb_scope") {
                val ans = (a.custom ?: a.value).lowercase()
                when {
                    ans.contains("trim_only") || ans.contains("keep existing") || ans.contains("trim only") || a.value == "plumb_trim_only" -> {
                        flags["keep_valve"] = true
                        flags["drain_relocate"] = false
                        force += Phases.PLUMBING
                    }
                    ans.contains("relocate") || a.value == "plumb_relocate" -> {
                        flags["drain_relocate"] = true
                        flags["keep_valve"] = false
                        force += Phases.PLUMBING
                    }
                    ans.contains("none") || a.value == "plumb_none" -> {
                        exclude += Phases.PLUMBING
                    }
                    else -> {
                        force += Phases.PLUMBING
                    }
                }
            }

            if (q.id == "q_dumpster") {
                val ans = (a.custom ?: a.value).lowercase()
                if (ans.contains("no") || ans.contains("myself") || ans.contains("haul") || a.value == "dump_no") {
                    flags["no_dumpster"] = true
                    flags["dumpster_rental"] = false
                } else if (a.value == "dump_yes" || ans.contains("yes")) {
                    flags["dumpster_rental"] = true
                    flags["no_dumpster"] = false
                    force += Phases.DEMO
                }
            }

            if (q.id == "q_paint_after_drywall" || q.id == "q_paint" || q.id == "q_paint_trim" || q.id == "q_paint_included") {
                val ans = (a.custom ?: opt?.label ?: a.value).lowercase()
                if (ans.startsWith("no") || ans.contains("no paint") || ans.contains("excluded") || a.value == "paint_no" || a.value == "paint_customer" || a.value == "trim_paint_no") {
                    exclude += Phases.PAINT
                } else {
                    force += Phases.PAINT
                }
            }

            if (q.id == "q_site_protection") {
                val ans = (a.custom ?: a.value).lowercase()
                if (ans.contains("no") || a.value == "prot_no") {
                    exclude += Phases.SITEPREP
                } else {
                    force += Phases.SITEPREP
                    flags["floor_protection"] = true
                }
            }

            if (q.id == "q_flooring_companions" || q.id == "q_underlayment" || q.id == "q_transitions" || q.prompt.contains("underlayment", ignoreCase = true)) {
                val ans = (a.custom ?: opt?.label ?: a.value).lowercase()
                if (a.value == "flooring_comp_client" || ans.contains("client") || ans.contains("homeowner") || ans.contains("customer")) {
                    flags["client_supplies_underlayment"] = true
                    flags["client_supplies_transitions"] = true
                } else {
                    flags["client_supplies_underlayment"] = false
                    flags["client_supplies_transitions"] = false
                }
            }

            // Round Seven Fix 1: Binding scope constraints from deck questions & free-text custom answers
            val customOrAns = (a.custom ?: opt?.label ?: a.value).lowercase()
            if (Regex("""\bno\s+new\s+(?:deck\s+)?joists?\b|\bjust\s+adding\s+hardware\b|\breuse\s+(?:existing\s+)?joists?\b|\bexisting\s+joists?\s+reused\b""").containsMatchIn(customOrAns)) {
                flags["no_new_joists"] = true
                flags["reuse_existing_joists"] = true
                flags["replace_joists"] = false
            }
            if (customOrAns.contains("joist hanger") || customOrAns.contains("just adding hardware")) {
                flags["deck_joist_hangers"] = true
            }
            if (Regex("""\bfree[\s-]?standing\b|\bnot\s+attached\b""").containsMatchIn(customOrAns)) {
                flags["deck_freestanding"] = true
                flags["deck_attached"] = false
                flags["no_new_ledger"] = true
            }
            if (Regex("""\bno\s+(?:new\s+)?ledger\b|\bold\s+ledger\s+reused\b|\breuse\s+(?:old\s+)?ledger\b""").containsMatchIn(customOrAns)) {
                flags["no_new_ledger"] = true
            }
            if (customOrAns.contains("stainless")) {
                flags["fastener_stainless"] = true
            }
            if (customOrAns.contains("hidden fastener")) {
                flags["fastener_hidden"] = true
            }
            if (Regex("""\b(?:new|build)\s+stairs?\b""").containsMatchIn(customOrAns)) {
                flags["deck_stairs_new"] = true
            }
            Regex("""\b(\d+)\s*(?:replacement\s+)?(?:4x4\s+)?posts?\b""").find(customOrAns)?.groupValues?.get(1)?.toDoubleOrNull()?.let { n ->
                if (n > 0.0) takeoff[TakeoffKeys.POST_COUNT] = n
            }
            Regex("""\b(\d+)\s*(?:concrete\s+)?(?:deck|pier)\s*blocks?\b""").find(customOrAns)?.groupValues?.get(1)?.toDoubleOrNull()?.let { n ->
                if (n > 0.0) {
                    takeoff["deck.blocks"] = n
                    flags["deck_blocks"] = true
                }
            }
            Regex("""\b(\d+)\s*(?:existing\s+)?joists?\b""").find(customOrAns)?.groupValues?.get(1)?.toDoubleOrNull()?.let { n ->
                if (n > 0.0) takeoff[TakeoffKeys.JOIST_COUNT] = n
            }
            Regex("""\b(12|16|24)\s*(?:in\.?|\")?\s*(?:o\.?c\.?|on\s+center)\b""").find(customOrAns)?.groupValues?.get(1)?.toDoubleOrNull()?.let { sp ->
                takeoff["deck.joist_spacing_in"] = sp
            }
            if (Regex("""\bunder\s+3\s*ft\b|\bshort\s+posts?\b""").containsMatchIn(customOrAns)) {
                takeoff["deck.post_height_ft"] = 2.5
                takeoff.putIfAbsent("deck.height_ft", 2.5)
                flags["deck_short_posts"] = true
            }

            // Round Eight Fix 1: Deck height / stair rise / width & rim/blocking binding answers
            if (q.id == "q_deck_height") {
                val chosenNumeric = opt?.numeric
                if (chosenNumeric != null && a.custom.isNullOrBlank()) {
                    takeoff["deck.height_ft"] = chosenNumeric
                    takeoff["deck.post_height_ft"] = chosenNumeric
                    if (chosenNumeric <= 3.0) flags["deck_short_posts"] = true
                } else {
                    Regex("""(\d+(?:\.\d+)?)\s*(?:in\.?|inch(?:es)?|")""").find(customOrAns)?.groupValues?.get(1)?.toDoubleOrNull()?.let { inches ->
                        if (inches > 0.0) {
                            val ft = inches / 12.0
                            takeoff["deck.height_ft"] = ft
                            takeoff["deck.post_height_ft"] = ft
                            if (ft <= 3.5) flags["deck_short_posts"] = true
                        }
                    } ?: Regex("""(\d+(?:\.\d+)?)\s*(?:ft|feet|')""").find(customOrAns)?.groupValues?.get(1)?.toDoubleOrNull()?.let { ft ->
                        if (ft > 0.0) {
                            takeoff["deck.height_ft"] = ft
                            takeoff["deck.post_height_ft"] = ft
                            if (ft <= 3.5) flags["deck_short_posts"] = true
                        }
                    }
                }
            }
            Regex("""\b(\d+)\s*(?:steps?|risers?|treads?)\b""").find(customOrAns)?.groupValues?.get(1)?.toDoubleOrNull()?.let { steps ->
                if (steps > 0.0) takeoff["deck.stair_steps"] = steps
            }
            Regex("""(\d+(?:\.\d+)?)\s*(?:ft|feet|')\s*wide\b""").find(customOrAns)?.groupValues?.get(1)?.toDoubleOrNull()?.let { w ->
                if (w > 0.0) takeoff["deck.stair_width_ft"] = w
            }
            if (Regex("""\bdouble\s+(?:the\s+)?(?:front\s+)?rim\b|\bnew\s+2x8\b|\brim\s+doubling\b""").containsMatchIn(customOrAns)) {
                flags["deck_rim_double"] = true
                flags["deck_partial_reframe"] = true
            }
            if (Regex("""\breplace\s+(?:the\s+)?rim\b""").containsMatchIn(customOrAns)) {
                flags["deck_rim_replace"] = true
                flags["deck_partial_reframe"] = true
            }
            if (customOrAns.contains("blocking")) {
                flags["deck_blocking"] = true
                flags["deck_partial_reframe"] = true
            }
            if (q.id == "q_wall_stud_spacing") {
                val sp = opt?.numeric ?: Regex("""\b(12|16|24)\b""").find(customOrAns)?.groupValues?.get(1)?.toDoubleOrNull()
                if (sp != null && sp > 0.0) {
                    takeoff["wall.stud_spacing_in"] = sp
                }
            }
        }

        // Propagate per-item JobSpec suppliers into canonical trade flags
        currentSpec?.items?.forEach { item ->
            if (item.supplier == Supplier.CLIENT && item.trade.isNotBlank()) {
                flags["client_supplies_${item.trade.lowercase()}"] = true
            }
        }

        return AnswerEffects(
            takeoff = takeoff,
            forcePhases = force,
            excludePhases = exclude,
            notes = notes,
            flags = flags,
            raw = raw,
            spec = if (specModified) currentSpec else null
        )
    }

    // ─── Parsing model output ────────────────────────────────────────────────

    private fun extractQuestions(raw: String): List<JSONObject>? {
        val clean = raw.trim().removeSurrounding("```json", "```").trim()
        val startIdx = clean.indexOf('[')
        val endIdx = clean.lastIndexOf(']')
        if (startIdx != -1 && endIdx > startIdx) {
            val jsonArrayStr = clean.substring(startIdx, endIdx + 1)
            val arr = try { JSONArray(jsonArrayStr) } catch (_: Exception) { return null }
            val list = mutableListOf<JSONObject>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(obj)
            }
            return list
        }
        val objStart = clean.indexOf('{')
        val objEnd = clean.lastIndexOf('}')
        if (objStart != -1 && objEnd > objStart) {
            val jsonObj = try { JSONObject(clean.substring(objStart, objEnd + 1)) } catch (_: Exception) { return null }
            val questionsArr = jsonObj.optJSONArray("questions") ?: jsonObj.optJSONArray("items") ?: return null
            val list = mutableListOf<JSONObject>()
            for (i in 0 until questionsArr.length()) {
                val obj = questionsArr.optJSONObject(i) ?: continue
                list.add(obj)
            }
            return list
        }
        return null
    }

    /**
     * Parses the generator's JSON. Every field is validated; a malformed question
     * is dropped rather than crashing, and if nothing survives the caller falls
     * back to the scaffold.
     */
    fun parseModel(raw: String): List<Question> {
        val arr = extractQuestions(raw) ?: return emptyList()
        val out = mutableListOf<Question>()

        for (o in arr) {
            val prompt = o.optString("prompt", "").trim()
            if (prompt.isEmpty()) continue

            val pLower = prompt.lowercase()
            if (pLower.contains("sheen") || pLower.contains("color") || pLower.contains("gloss") ||
                pLower.contains("eggshell") || pLower.contains("shade") || pLower.contains("tint")
            ) {
                continue
            }

            val id = o.optString("id", "").trim().ifBlank {
                "qm_" + UUID.randomUUID().toString().take(8)
            }

            val kind = when (o.optString("kind", "choice").lowercase()) {
                "scope" -> QuestionKind.SCOPE
                "measurement" -> QuestionKind.MEASUREMENT
                else -> QuestionKind.CHOICE
            }

            val emoji = o.optString("emoji", "").trim().ifBlank { inferEmoji(prompt) }
            val recommendedVal = o.optString("recommended", "").trim()

            val optsJson = o.optJSONArray("options") ?: JSONArray()
            val options = mutableListOf<QuestionOption>()
            for (i in 0 until optsJson.length()) {
                val oo = optsJson.optJSONObject(i) ?: continue
                val label = oo.optString("label", "").trim()
                if (label.isEmpty()) continue
                val optVal = oo.optString("value", label.lowercase().replace(' ', '_').take(24))

                // Never let the model create a duplicate "Other" option — the wizard UI provides one
                val lblLower = label.lowercase()
                val valLower = optVal.lowercase()
                if (lblLower == "other" || lblLower.startsWith("other") || lblLower == "something else" ||
                    valLower == "other" || valLower.endsWith("_other") || valLower.startsWith("other_")) {
                    continue
                }

                val impliesArr = oo.optJSONArray("implies")
                val implies = mutableListOf<String>()
                if (impliesArr != null) {
                    for (j in 0 until impliesArr.length()) {
                        impliesArr.optString(j, "").takeIf { it.isNotBlank() }?.let { implies += it }
                    }
                }
                val isRec = oo.optBoolean("isRecommended", false) ||
                    oo.optBoolean("recommended", false) ||
                    (recommendedVal.isNotBlank() && (optVal == recommendedVal || label.equals(recommendedVal, ignoreCase = true)))

                options += QuestionOption(
                    value = optVal,
                    label = label,
                    numeric = if (oo.has("numeric")) oo.optDouble("numeric") else null,
                    implies = implies,
                    isRecommended = isRec
                )
            }
            if (options.isEmpty()) continue

            // Ensure at least one option is starred if none were explicitly marked
            val finalOptions = if (options.none { it.isRecommended }) {
                options.mapIndexed { idx, opt -> if (idx == 0) opt.copy(isRecommended = true) else opt }
            } else {
                options
            }

            val showIfJson = o.optJSONObject("showIf")
            val showIf = if (showIfJson != null) {
                val qid = showIfJson.optString("questionId", "")
                val valsArr = showIfJson.optJSONArray("values")
                val vals = mutableListOf<String>()
                if (valsArr != null) for (i in 0 until valsArr.length()) {
                    valsArr.optString(i, "").takeIf { it.isNotBlank() }?.let { vals += it }
                }
                if (qid.isNotBlank() && vals.isNotEmpty()) ShowIf(qid, vals) else null
            } else null

            val slot = o.optString("slot", "").trim().takeIf { it.isNotBlank() }
            out += Question(
                id = id,
                prompt = prompt.take(160),
                help = o.optString("help", "").trim().take(180),
                kind = kind,
                options = finalOptions.take(6),
                allowCustom = o.optBoolean("allowCustom", true),
                targetKey = o.optString("targetKey", "").takeIf { it.isNotBlank() },
                showIf = showIf,
                important = o.optBoolean("important", false),
                fromModel = true,
                emoji = emoji,
                recommendedValue = recommendedVal.takeIf { it.isNotBlank() },
                slot = slot
            )
        }
        return out.take(MAX_QUESTIONS)
    }

    fun gapQuestionsFor(spec: JobSpec, phases: Collection<String>): List<Question> {
        val out = mutableListOf<Question>()
        if (spec.item("drywall.patch") != null && spec.item("drywall.patch")?.qty == null) {
            out += measurement(
                id = "q_drywall_sqft",
                prompt = "Wall area needing patch/new board (sq ft)",
                help = "Area of drywall or backer board to hang, tape, and finish.",
                targetKey = TakeoffKeys.DRYWALL_SQFT,
                emoji = "🧱",
                options = listOf(
                    QuestionOption("dw_60", "60 sq ft (standard alcove / small section)", numeric = 60.0, isRecommended = true),
                    QuestionOption("dw_100", "100 sq ft (tall walls or ceiling patch)", numeric = 100.0),
                    QuestionOption("dw_160", "160 sq ft (entire room / large patch)", numeric = 160.0)
                ),
                important = true,
                slot = "drywall.patch.sqft"
            )
        }
        if (spec.item("paint.walls") != null && spec.item("paint.walls")?.qty == null) {
            out += measurement(
                id = "q_paint_sqft",
                prompt = "Area to repaint (sq ft)",
                help = "Wall and ceiling surface area receiving primer and finish coats.",
                targetKey = TakeoffKeys.PAINT_SQFT,
                emoji = "🎨",
                options = listOf(
                    QuestionOption("paint_80", "80 sq ft (patch / accent wall)", numeric = 80.0),
                    QuestionOption("paint_180", "180 sq ft (average room / wall area)", numeric = 180.0, isRecommended = true),
                    QuestionOption("paint_350", "350 sq ft (walls + ceiling + trim)", numeric = 350.0)
                ),
                important = true,
                slot = "paint.walls.sqft"
            )
        }
        return out
    }

    // ─── Merge scaffold + model ──────────────────────────────────────────────

    /**
     * Model questions first (they're job-specific), scaffold after (they're the
     * safety net). Uses slot-based de-duplication rather than size heuristics.
     */
    fun merge(scaffold: List<Question>, model: List<Question>, spec: JobSpec = JobSpec()): List<Question> {
        if (model.isEmpty()) return scaffold
        val modelSlots = model.mapNotNull { it.slot }.toSet()
        val modelPrompts = model.map { it.prompt.lowercase().trim() }

        // Drop model questions whose slot is already filled in the spec
        val validModel = model.filter { m ->
            !isSlotFilled(m.slot, spec)
        }

        val keptScaffold = scaffold.filter { s ->
            // Drop scaffold if slot is covered by model question
            if (s.slot != null && s.slot in modelSlots) return@filter false
            // Drop scaffold if slot is already filled in spec
            if (isSlotFilled(s.slot, spec)) return@filter false
            // Drop if prompt is covered by model question
            val sPrompt = s.prompt.lowercase().trim()
            modelPrompts.none { mp ->
                mp.length > 8 && sPrompt.length > 8 &&
                    (mp.contains(sPrompt.take(18)) || sPrompt.contains(mp.take(18)))
            }
        }
        return (validModel + keptScaffold).take(MAX_QUESTIONS)
    }
}
