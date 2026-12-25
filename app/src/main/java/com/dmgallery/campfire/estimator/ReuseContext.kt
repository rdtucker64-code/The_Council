package com.dmgallery.campfire.estimator

/**
 * PER-CATEGORY, NEGATION-AWARE REUSE CONTEXT
 * ─────────────────────────────────────────────────────────────────────────────
 * Binds contractor reuse decisions from brief + clarifier answers (flags, notes,
 * raw answers) to takeoff suppression per category:
 *  - trim / baseboard / casing / molding
 *  - framing / joists
 *  - fixtures (valve / vanity / toilet / sink / shower)
 *  - door
 *  - flooring
 *
 * Rules:
 *  - An explicit "new / replace" answer for a category overrides an earlier reuse
 *    mention for that category (negation-aware).
 *  - Suppressing a reused primary NEVER suppresses small installation companions
 *    (finish nails, caulk, wood putty, silicone, screws, touch-up supplies).
 */
data class ReuseContext(
    val reuseTrim: Boolean = false,
    val reuseFraming: Boolean = false,
    val reuseFixtures: Boolean = false,
    val reuseDoor: Boolean = false,
    val reuseFlooring: Boolean = false
) {
    /**
     * True when [description] represents NEW primary material for a category the
     * contractor/client decided to reuse. Companion fasteners/caulk/touch-up stay billable.
     */
    fun isSuppressedByReuse(description: String, phaseId: String = ""): Boolean {
        val d = description.lowercase()
        val p = phaseId.lowercase()

        // Companions for reinstalling/touching up reused items stay billable (except framing nails billed for trim)
        val isFinishCompanion = d.contains("finish nail") || d.contains("brad nail") ||
            d.contains("18-gauge") || d.contains("18ga") || d.contains("16-gauge") ||
            d.contains("caulk") || d.contains("silicone") || d.contains("putty") ||
            d.contains("wood filler") || d.contains("touch-up") || d.contains("touch up") ||
            d.contains("adhesive") || d.contains("glue") || d.contains("hanger") ||
            d.contains("screw") || d.contains("wax ring") || d.contains("supply line")
        if (isFinishCompanion) return false

        if (reuseTrim) {
            val isNewTrimMaterial = d.contains("baseboard") || d.contains("shoe molding") ||
                d.contains("quarter round") || d.contains("casing") ||
                (d.contains("trim") && !d.contains("trim kit") && !d.contains("shower") && !d.contains("faucet") && !d.contains("valve")) ||
                d.contains("molding") || d.contains("moulding")
            // Framing nails billed inside finish_carpentry/trim phase when reusing trim are junk
            val isTrimFramingNails = (p.contains("trim") || p == Phases.FINISH_CARPENTRY) &&
                d.contains("framing nail")
            if (isNewTrimMaterial || isTrimFramingNails) return true
        }

        if (reuseFraming) {
            val isNewJoistOrStud = (d.contains("joist") && !d.contains("hanger") && !d.contains("rim") && !d.contains("blocking")) ||
                (d.contains("framing lumber") && !d.contains("rim") && !d.contains("blocking") && !d.contains("post"))
            if (isNewJoistOrStud) return true
        }

        if (reuseFixtures) {
            val isNewFixturePrimary = (d.contains("mixing valve") || d.contains("shower valve") ||
                d.contains("vanity cabinet") || d.contains("pedestal sink") || d.contains("toilet")) &&
                !d.contains("reused")
            if (isNewFixturePrimary) return true
        }

        if (reuseDoor) {
            val isNewDoorUnit = ScopeCostCalculator.isDoorOrWindowUnitDescription(d) && d.contains("door")
            if (isNewDoorUnit) return true
        }

        if (reuseFlooring) {
            val isNewFlooringPrimary = d.contains("lvp") || d.contains("vinyl plank") ||
                d.contains("laminate") || d.contains("hardwood") || d.contains("flooring plank")
            if (isNewFlooringPrimary) return true
        }

        return false
    }

    companion object {
        val NONE = ReuseContext()

        private val REUSE_TRIM_RE = Regex(
            """(?i)\b(?:reuse|reusing|re-?use|salvage|salvaging|reinstall|re-?install|keep(?:ing)?)\b[^.\n,;]{0,40}\b(?:existing\s+)?(?:baseboards?|trim|molding|moulding|casing|shoe\s+molding)\b|\b(?:existing\s+)?(?:baseboards?|trim|molding|moulding)\b[^.\n,;]{0,30}\b(?:reused?|salvaged?|kept|reinstalled?)\b"""
        )
        private val NEW_TRIM_RE = Regex(
            """(?i)\b(?:new|replace|replacing|install\s+new|supply\s+new)\b[^.\n,;]{0,30}\b(?:baseboards?|trim|molding|moulding|casing)\b"""
        )

        private val REUSE_FRAMING_RE = Regex(
            """(?i)\b(?:reuse|reusing|keep(?:ing)?)\b[^.\n,;]{0,35}\b(?:existing\s+)?(?:joists?|framing|frame|studs?)\b|\bno\s+new\s+(?:deck\s+)?joists?\b"""
        )
        private val NEW_FRAMING_RE = Regex(
            """(?i)\b(?:replace\s+(?:all\s+)?(?:joists?|framing)|new\s+(?:deck\s+)?joists?|frame\s+new\s+joists?)\b"""
        )

        private val REUSE_FIXTURES_RE = Regex(
            """(?i)\b(?:reuse|reusing|keep(?:ing)?|retain(?:ing)?)\b[^.\n,;]{0,35}\b(?:existing\s+)?(?:mixing\s+valve|shower\s+valve|valve|vanity|toilet|sink|fixture)\b"""
        )
        private val NEW_FIXTURES_RE = Regex(
            """(?i)\b(?:new|replace|replacing|install\s+new)\b[^.\n,;]{0,25}\b(?:mixing\s+valve|shower\s+valve|vanity|toilet|sink)\b"""
        )

        private val REUSE_DOOR_RE = Regex(
            """(?i)\b(?:reuse|reusing|keep(?:ing)?|rehang(?:ing)?|salvage)\b[^.\n,;]{0,30}\b(?:existing\s+)?door\b"""
        )
        private val NEW_DOOR_RE = Regex(
            """(?i)\b(?:new|replace|replacing|install\s+(?:a\s+|new\s+)?)\b[^.\n,;]{0,30}\b(?:pre[\s-]?hung\s+)?door\b"""
        )

        private val REUSE_FLOORING_RE = Regex(
            """(?i)\b(?:reuse|reusing|keep(?:ing)?|salvage)\b[^.\n,;]{0,30}\b(?:existing\s+)?(?:flooring|lvp|hardwood|tile)\b"""
        )
        private val NEW_FLOORING_RE = Regex(
            """(?i)\b(?:new|replace|replacing|install\s+new)\b[^.\n,;]{0,30}\b(?:flooring|lvp|vinyl\s+plank|hardwood|tile|laminate)\b"""
        )

        fun from(brief: String, answerEffects: AnswerEffects = AnswerEffects()): ReuseContext {
            val answerText = (answerEffects.notes + answerEffects.raw.values).joinToString("\n")
            val combined = "$brief\n$answerText"

            // Per-category resolution: explicit answer-level "new/replace" overrides earlier brief reuse mention,
            // and explicit answer-level "reuse" overrides earlier brief "new/replace" mention.
            val trimFlagReuse = answerEffects.flags["reuse_trim"] == true ||
                answerEffects.flags["reuse_baseboard"] == true ||
                answerEffects.flags["salvage_baseboard"] == true
            val trimFlagNew = answerEffects.flags["new_trim"] == true ||
                answerEffects.flags["replace_trim"] == true ||
                answerEffects.flags["new_baseboard"] == true
            val reuseTrim = when {
                trimFlagNew -> false
                trimFlagReuse -> true
                NEW_TRIM_RE.containsMatchIn(answerText) && !REUSE_TRIM_RE.containsMatchIn(answerText) -> false
                REUSE_TRIM_RE.containsMatchIn(answerText) -> true
                else -> REUSE_TRIM_RE.containsMatchIn(brief) && !NEW_TRIM_RE.containsMatchIn(brief)
            }

            val reuseFraming = when {
                answerEffects.flags["replace_joists"] == true -> false
                answerEffects.flags["no_new_joists"] == true || answerEffects.flags["reuse_existing_joists"] == true -> true
                NEW_FRAMING_RE.containsMatchIn(answerText) -> false
                REUSE_FRAMING_RE.containsMatchIn(answerText) -> true
                else -> REUSE_FRAMING_RE.containsMatchIn(combined) && !NEW_FRAMING_RE.containsMatchIn(combined)
            }

            val reuseFixtures = when {
                answerEffects.flags["replace_valve"] == true || answerEffects.flags["new_fixtures"] == true -> false
                answerEffects.flags["keep_valve"] == true || answerEffects.flags["reuse_fixtures"] == true -> true
                NEW_FIXTURES_RE.containsMatchIn(answerText) && !REUSE_FIXTURES_RE.containsMatchIn(answerText) -> false
                REUSE_FIXTURES_RE.containsMatchIn(answerText) -> true
                else -> REUSE_FIXTURES_RE.containsMatchIn(brief) && !NEW_FIXTURES_RE.containsMatchIn(brief)
            }

            val reuseDoor = when {
                answerEffects.flags["new_door"] == true -> false
                answerEffects.flags["reuse_door"] == true -> true
                NEW_DOOR_RE.containsMatchIn(answerText) -> false
                REUSE_DOOR_RE.containsMatchIn(answerText) -> true
                else -> REUSE_DOOR_RE.containsMatchIn(brief) && !NEW_DOOR_RE.containsMatchIn(brief)
            }

            val reuseFlooring = when {
                answerEffects.flags["new_flooring"] == true -> false
                answerEffects.flags["reuse_flooring"] == true -> true
                NEW_FLOORING_RE.containsMatchIn(answerText) -> false
                REUSE_FLOORING_RE.containsMatchIn(answerText) -> true
                else -> REUSE_FLOORING_RE.containsMatchIn(brief) && !NEW_FLOORING_RE.containsMatchIn(brief)
            }

            return ReuseContext(
                reuseTrim = reuseTrim,
                reuseFraming = reuseFraming,
                reuseFixtures = reuseFixtures,
                reuseDoor = reuseDoor,
                reuseFlooring = reuseFlooring
            )
        }
    }
}
