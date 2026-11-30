package com.dmgallery.campfire.estimator

/**
 * DETERMINISTIC SCOPE EVIDENCE
 * ─────────────────────────────────────────────────────────────────────────────
 * The planner pass (P1) proposes which trades a job needs. Small models are bad
 * at this in a specific, predictable way: they over-include. Ask for "a basement
 * bathroom" and you get plumbing, electrical, drywall, paint, AND roofing,
 * siding, foundation — because those are things that appear in construction
 * estimates, and the model has no notion of this job's boundary.
 *
 * So the model's list is treated as a *proposal*. This file decides what survives,
 * by looking for positive evidence in two independent places:
 *
 *   1. the brief text (keyword families, with negation handling)
 *   2. the takeoff measurements the user actually supplied
 *
 * A phase with no evidence from either is dropped, even if the model asked for it.
 * That is the difference between "generated a scope" and "generated a plausible
 * looking scope", and it's why the resulting quote has fewer surprises.
 *
 * Deliberately keyword-based rather than another LLM call: it's instant, free,
 * fully offline, and — most importantly — auditable. If a phase is missing from
 * your estimate you can see exactly why it was excluded.
 */

object DeterministicScope {

    /**
     * Keywords per phase. Weighted: a strong, unambiguous hit scores 2.0, a weak
     * or ambiguous one 1.0. Keep these lowercase.
     */
    private data class Signal(val strong: List<String>, val weak: List<String> = emptyList())

    private val SIGNALS: Map<String, Signal> = mapOf(
        Phases.DEMO to Signal(
            strong = listOf(
                "demo", "demol", "demolition", "tear out", "tear-out", "tearout", "tare out",
                "rip out", "rip-out", "strip out", "gut", "remove existing", "removing existing",
                "excavat", "take down", "taking down", "haul away old", "shower demo", "stall demo",
                "replace existing", "replacement", "replace the"
            ),
            weak = listOf("remove", "removal", "existing", "old", "replace", "convert")
        ),
        Phases.SITEPREP to Signal(
            strong = listOf("site prep", "dust wall", "containment", "floor protection", "staging", "drop cloth", "drop cloths", "tarp", "tarps", "runner", "runners"),
            weak = listOf("protect", "prep")
        ),
        Phases.FOUNDATION to Signal(
            strong = listOf(
                "foundation", "footing", "footings", "slab", "piers", "pier ", "frost wall",
                "sonotube", "concrete pour", "stem wall", "deck block", "deck blocks", "pier block", "pier blocks", "post base", "gravel base", "gravel pad"
            ),
            weak = listOf("concrete", "grade", "grading", "excavation", "gravel")
        ),
        Phases.FRAMING to Signal(
            strong = listOf(
                "framing", "frame ", "reframe", "stud wall", "studs", "joist", "joists",
                "header", "load bearing", "load-bearing", "deck", "shed", "addition",
                "bump out", "bump-out", "garage", "build a", "new wall", "structure",
                "shower curb", "curb framing", "wall framing"
            ),
            weak = listOf("partition", "curb", "blocking")
        ),
        Phases.ROOFING to Signal(
            strong = listOf(
                "roof", "re-roof", "reroof", "shingle", "shingles", "rafter", "rafters",
                "gable", "dormer", "ice dam", "ice dam", "flashing", "sheath the roof"
            ),
            weak = listOf("ceiling", "attic")
        ),
        Phases.SIDING to Signal(
            strong = listOf(
                "siding", "clapboard", "hardie", "fiber cement", "soffit", "fascia",
                "house wrap", "exterior wall", "exterior sheathing"
            ),
            weak = listOf("exterior", "trim out")
        ),
        Phases.WINDOWS_DOORS to Signal(
            strong = listOf(
                "window", "windows", "door", "doors", "slider", "patio door", "entry door",
                "egress", "replace the door", "new door"
            ),
            weak = listOf("opening", "openings")
        ),
        Phases.ELECTRICAL to Signal(
            strong = listOf(
                "electric", "electrical", "outlet", "outlets", "receptacle", "receptacles",
                "switch", "switches", "rewire", "wiring", "circuit", "circuits", "panel",
                "breaker", "gfci", "afci", "light fixture", "lighting", "sconce",
                "recessed", "ceiling fan", "subpanel"
            ),
            weak = listOf("light", "lights", "power")
        ),
        Phases.PLUMBING to Signal(
            strong = listOf(
                "plumb", "plumbing", "sink", "toilet", "tub", "shower", "faucet",
                "drain", "water line", "supply line", "pex", "shutoff", "water heater",
                "rough-in", "rough in", "vanity hook", "laundry hook", "shower valve",
                "shower pan", "shower drain", "mixing valve", "cartridge"
            ),
            weak = listOf("water", "vanity", "bathroom", "kitchen", "pipe", "pipes")
        ),
        Phases.HVAC to Signal(
            strong = listOf(
                "hvac", "heating", "furnace", "boiler", "duct", "ductwork", "mini split",
                "minisplit", "mini-split", "heat pump", "air condition", "radiator",
                "register", "ventilation", "erv", "hrv"
            ),
            weak = listOf("heat", "vent", "ac ")
        ),
        Phases.INSULATION to Signal(
            strong = listOf(
                "insulat", "spray foam", "batt", "r-value", "r value", "cellulose",
                "rigid foam", "vapor barrier"
            ),
            weak = listOf("thermal", "energy")
        ),
        Phases.DRYWALL to Signal(
            strong = listOf(
                "drywall", "sheetrock", "gypsum", "mud and tape", "mudding", "taping",
                "plaster", "skim coat", "corner bead", "cement board", "backer board",
                "hardiebacker", "durock", "greenboard", "waterproof board"
            ),
            weak = listOf("wallboard", "hang board")
        ),
        Phases.FINISH_CARPENTRY to Signal(
            strong = listOf(
                "trim", "baseboard", "casing", "crown", "moulding", "molding",
                "built-in", "built in", "cabinet", "cabinets", "door slab", "shelving",
                "stair", "railing", "wainscot"
            ),
            weak = listOf("finish", "woodwork")
        ),
        Phases.PAINT to Signal(
            strong = listOf(
                "paint", "painting", "repaint", "primer", "stain", "finish coat",
                "latex", "enamel", "wall color"
            ),
            weak = listOf("finish", "coat")
        ),
        Phases.FIXTURES to Signal(
            strong = listOf(
                "tile", "tiling", "flooring", "lvp", "vinyl plank", "laminate",
                "hardwood", "carpet", "vanity", "countertop", "fixture install",
                "install fixtures", "toilet install", "sink install", "shower stall",
                "shower unit", "shower surround", "shower door", "glass door",
                "shower base", "acrylic stall", "fiberglass unit"
            ),
            weak = listOf("floor", "floors", "fixture", "fixtures")
        ),
        Phases.CLEANUP to Signal(
            strong = listOf("clean", "cleanup", "clean up", "final clean", "debris", "haul"),
            weak = listOf("disposal", "dumpster")
        )
    )

    /**
     * Measuring something is strong evidence you intend to work on it. This is the
     * second, independent channel: even if the brief is vague, a filled-in takeoff
     * field is the user telling us what the job involves.
     */
    private val TAKEOFF_IMPLIES: Map<String, List<String>> = mapOf(
        TakeoffKeys.DECK_SQFT to listOf(Phases.FRAMING, Phases.FIXTURES),
        TakeoffKeys.ROOF_SQFT to listOf(Phases.ROOFING),
        TakeoffKeys.SIDING_SQFT to listOf(Phases.SIDING),
        TakeoffKeys.DRYWALL_SQFT to listOf(Phases.DRYWALL, Phases.FINISH_CARPENTRY),
        TakeoffKeys.INSULATION_SQFT to listOf(Phases.INSULATION),
        TakeoffKeys.PAINT_SQFT to listOf(Phases.PAINT),
        TakeoffKeys.OUTLET_COUNT to listOf(Phases.ELECTRICAL),
        TakeoffKeys.SWITCH_COUNT to listOf(Phases.ELECTRICAL),
        TakeoffKeys.LIGHT_COUNT to listOf(Phases.ELECTRICAL),
        TakeoffKeys.CIRCUIT_COUNT to listOf(Phases.ELECTRICAL),
        TakeoffKeys.FIXTURE_COUNT to listOf(Phases.PLUMBING),
        TakeoffKeys.ROUGH_IN_FT to listOf(Phases.PLUMBING),
        TakeoffKeys.DOOR_COUNT to listOf(Phases.FINISH_CARPENTRY, Phases.WINDOWS_DOORS),
        TakeoffKeys.WINDOW_COUNT to listOf(Phases.WINDOWS_DOORS)
    )

    /** Phrases that flip the meaning of a nearby keyword. */
    private val NEGATIONS = listOf(
        "no ", "not ", "without ", "n't ", "don't ", "do not ", "doesn't ",
        "excluding ", "except ", "aside from ", "leave the ", "keep the "
    )

    // ─── Public API ──────────────────────────────────────────────────────────

    data class Evidence(val phase: String, val score: Double, val reason: String)

    /**
     * Scores every phase against the brief and the takeoff inputs.
     * A score of 0 means "no evidence this trade is part of this job".
     */
    fun score(brief: String, inputs: TakeoffInputs): List<Evidence> {
        val text = normalise(brief)
        val out = mutableListOf<Evidence>()

        SIGNALS.forEach { (phase, signal) ->
            var s = 0.0
            val hits = mutableListOf<String>()

            signal.strong.forEach { kw ->
                if (hasPositive(text, kw)) { s += 2.0; hits += kw }
            }
            signal.weak.forEach { kw ->
                if (hasPositive(text, kw)) { s += 1.0; hits += kw }
            }

            val fromTakeoff = TAKEOFF_IMPLIES.entries
                .filter { it.value.contains(phase) && inputs.has(it.key) }
                .map { it.key }
            if (fromTakeoff.isNotEmpty()) {
                s += 2.0 * fromTakeoff.size
                hits += fromTakeoff.map { "measured:$it" }
            }

            if (s > 0.0) {
                out += Evidence(phase, s, hits.distinct().take(4).joinToString(", "))
            }
        }

        // Cleanup is real on every job that disturbs anything, but only if
        // something else is happening — an empty scope stays empty.
        if (out.isNotEmpty() && out.none { it.phase == Phases.CLEANUP }) {
            out += Evidence(Phases.CLEANUP, 1.0, "implied by any active work")
        }

        return out.sortedBy { Phases.index(it.phase) }
    }

    /**
     * Filters a model-proposed phase list down to phases with evidence.
     * Returns the survivors plus the rejected ids, so the caller can warn.
     */
    fun filter(proposed: List<String>, brief: String, inputs: TakeoffInputs): Pair<List<String>, List<String>> {
        val evidence = score(brief, inputs).associate { it.phase to it.score }
        val keep = proposed.filter { (evidence[it] ?: 0.0) > 0.0 }.distinct().sortedBy { Phases.index(it) }
        val drop = proposed.filter { (evidence[it] ?: 0.0) <= 0.0 }
        return keep to drop
    }

    /** Full selection when the planner produced nothing usable. */
    fun select(brief: String, inputs: TakeoffInputs): List<Evidence> = score(brief, inputs)

    /**
     * Maps a plain exclusion word ("roofing", "plumbing", "electrical") onto a
     * canonical phase id, so "no roofing" can suppress the ROOFING phase without
     * the caller needing a lookup table.
     */
    fun phaseForWord(word: String): String? {
        val w = word.lowercase().trim()
        if (w.isEmpty()) return null
        return Phases.ORDER.firstOrNull { phase ->
            phase == w ||
                Phases.display(phase).equals(w, ignoreCase = true) ||
                phase.replace('_', ' ') == w ||
                // Prefix match handles "plumb", "elect", "insulat"
                (w.length >= 4 && phase.replace('_', ' ').startsWith(w))
        }
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    private fun normalise(s: String): String =
        " " + s.lowercase().replace(Regex("\\s+"), " ") + " "

    /**
     * True when [keyword] appears and is not preceded by a negation within the
     * same clause. Catches "no plumbing needed" and "without touching the roof",
     * which a naive contains() would score as positive evidence.
     */
    private fun hasPositive(text: String, keyword: String): Boolean {
        var from = 0
        while (true) {
            val idx = text.indexOf(keyword, from)
            if (idx < 0) return false
            val windowStart = (idx - 24).coerceAtLeast(0)
            val window = text.substring(windowStart, idx + keyword.length)
            val negated = NEGATIONS.any { n ->
                val nIdx = window.lastIndexOf(n)
                nIdx >= 0 && nIdx > window.length - 28
            }
            if (!negated) return true
            from = idx + keyword.length
        }
    }

    /**
     * Human-readable explanation for the audit trail / warnings. Shown on the
     * review screen so a missing phase is explicable rather than mysterious.
     */
    fun explain(brief: String, inputs: TakeoffInputs): String {
        val ev = score(brief, inputs)
        if (ev.isEmpty()) return "No trade keywords or measurements recognised."
        return ev.joinToString("\n") { "• ${Phases.display(it.phase)} ← ${it.reason}" }
    }
}
