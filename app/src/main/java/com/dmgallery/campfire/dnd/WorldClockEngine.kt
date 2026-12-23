package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/**
 * Shared effect vocabulary used by both [ScheduledWorldEvent] (Step 2a) and
 * modular Episode Skeletons (Step 2b) so timed events and episode modules share one engine.
 */
enum class WorldEffectKind {
    SPAWN_ENCOUNTER,
    SET_COUNTER,
    DELTA_COUNTER,
    UNLOCK_LOCATION,
    LOCK_LOCATION,
    REVEAL_FACT,
    // Step 2b episode/world effects (declared & serializable in Stage 2; applied in Stage 3)
    END_EPISODE,
    SET_NPC_STATE,
    DELTA_NPC_ATTITUDE,
    GIVE_ITEM,
    SPEND_ITEM,
    DELTA_GOLD,
    SET_FLAG,
    SET_STAGE,
    APPLY_WORLD_MUTATION,
    REVEAL_CLUE,
    GRANT_XP,
    UNKNOWN;

    companion object {
        fun parse(raw: String?): WorldEffectKind =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: UNKNOWN
    }
}

data class WorldEffectSpec(
    val kind: WorldEffectKind,
    val target: String = "",
    val value: String = "",
    val amount: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("kind", kind.name)
        if (target.isNotBlank()) put("target", target)
        if (value.isNotBlank()) put("value", value)
        if (amount != 0) put("amount", amount)
    }

    companion object {
        fun fromJson(o: JSONObject?): WorldEffectSpec? {
            if (o == null) return null
            return WorldEffectSpec(
                kind = WorldEffectKind.parse(o.optString("kind")),
                target = o.optString("target"),
                value = o.optString("value"),
                amount = o.optInt("amount", 0)
            )
        }
    }
}

/**
 * Shared condition vocabulary pairing with [WorldEffectSpec] for both scheduled events (Step 2a)
 * and modular Episode Skeletons (Step 2b).
 */
enum class WorldConditionKind {
    CLUE_FOUND,
    COUNTER_AT_LEAST,
    COUNTER_AT_MOST,
    TIME_PHASE,
    NPC_ATTITUDE_AT_LEAST,
    NPC_ATTITUDE_AT_MOST,
    LOCATION_ENTERED,
    AT_LOCATION,
    ITEM_HELD,
    ROLL_PASSED,
    STAGE_IS,
    FLAG_SET,
    NPC_STATE_IS,
    NPC_AT_LOCATION,
    UNKNOWN;

    companion object {
        fun parse(raw: String?): WorldConditionKind =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: UNKNOWN
    }
}

data class WorldConditionSpec(
    val kind: WorldConditionKind,
    val target: String = "",
    val threshold: Int = 0,
    val value: String = "",
    val negate: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("kind", kind.name)
        if (target.isNotBlank()) put("target", target)
        if (threshold != 0) put("threshold", threshold)
        if (value.isNotBlank()) put("value", value)
        if (negate) put("negate", true)
    }

    companion object {
        fun fromJson(o: JSONObject?): WorldConditionSpec? {
            if (o == null) return null
            return WorldConditionSpec(
                kind = WorldConditionKind.parse(o.optString("kind")),
                target = o.optString("target"),
                threshold = o.optInt("threshold", 0),
                value = o.optString("value"),
                negate = o.optBoolean("negate", false)
            )
        }
    }
}

/**
 * Boolean combinator tree over [WorldConditionSpec]:
 * - [AllOf] with empty children evaluates to `true`.
 * - [AnyOf] with empty children evaluates to `false`.
 */
sealed class ConditionExpr {
    data class Leaf(val spec: WorldConditionSpec) : ConditionExpr()
    data class AllOf(val children: List<ConditionExpr>) : ConditionExpr()
    data class AnyOf(val children: List<ConditionExpr>) : ConditionExpr()

    fun toJson(): JSONObject = when (this) {
        is Leaf -> JSONObject().apply {
            put("op", "LEAF")
            put("spec", spec.toJson())
        }
        is AllOf -> JSONObject().apply {
            put("op", "ALL_OF")
            put("children", JSONArray(children.map { it.toJson() }))
        }
        is AnyOf -> JSONObject().apply {
            put("op", "ANY_OF")
            put("children", JSONArray(children.map { it.toJson() }))
        }
    }

    companion object {
        fun fromJson(o: JSONObject?): ConditionExpr {
            if (o == null) return AllOf(emptyList())
            return when (o.optString("op").trim().uppercase()) {
                "LEAF" -> {
                    val spec = WorldConditionSpec.fromJson(o.optJSONObject("spec"))
                        ?: WorldConditionSpec(WorldConditionKind.UNKNOWN)
                    Leaf(spec)
                }
                "ANY_OF" -> {
                    val arr = o.optJSONArray("children")
                    val list = if (arr == null) emptyList() else (0 until arr.length()).map { fromJson(arr.optJSONObject(it)) }
                    AnyOf(list)
                }
                else -> {
                    val arr = o.optJSONArray("children")
                    val list = if (arr == null) emptyList() else (0 until arr.length()).map { fromJson(arr.optJSONObject(it)) }
                    AllOf(list)
                }
            }
        }
    }
}

/**
 * Read-only world state interface for pure, deterministic condition evaluation.
 */
interface WorldConditionContext {
    val minuteOfDay: Int
    val currentLocationId: String
    val stage: String
    val counters: List<WorldCounterState>
    val foundClues: Set<String>
    val npcAttitudes: Map<String, Int>
    val npcStates: Map<String, String>
    val npcLocations: Map<String, String>
    val visitedLocations: Set<String>
    val heldItems: Map<String, Int>
    val passedRolls: Set<String>
    val flags: Map<String, String>
}

/**
 * Default snapshot implementation of [WorldConditionContext].
 */
data class DefaultWorldConditionContext(
    override val minuteOfDay: Int = 480,
    override val currentLocationId: String = "",
    override val stage: String = "",
    override val counters: List<WorldCounterState> = emptyList(),
    override val foundClues: Set<String> = emptySet(),
    override val npcAttitudes: Map<String, Int> = emptyMap(),
    override val npcStates: Map<String, String> = emptyMap(),
    override val npcLocations: Map<String, String> = emptyMap(),
    override val visitedLocations: Set<String> = emptySet(),
    override val heldItems: Map<String, Int> = emptyMap(),
    override val passedRolls: Set<String> = emptySet(),
    override val flags: Map<String, String> = emptyMap()
) : WorldConditionContext

data class ScheduledWorldEvent(
    val id: String,
    val triggerAbsoluteMinute: Int,
    val title: String,
    val description: String = "",
    val effects: List<WorldEffectSpec> = emptyList(),
    val interrupts: Boolean = true,
    val fired: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("triggerAbsoluteMinute", triggerAbsoluteMinute)
        put("title", title)
        if (description.isNotBlank()) put("description", description)
        put("effects", JSONArray(effects.map { it.toJson() }))
        put("interrupts", interrupts)
        put("fired", fired)
    }

    companion object {
        fun fromJson(o: JSONObject?): ScheduledWorldEvent? {
            if (o == null) return null
            val id = o.optString("id").trim()
            if (id.isBlank()) return null
            val effArr = o.optJSONArray("effects")
            val effs = mutableListOf<WorldEffectSpec>()
            if (effArr != null) {
                for (i in 0 until effArr.length()) {
                    WorldEffectSpec.fromJson(effArr.optJSONObject(i))?.let { effs.add(it) }
                }
            }
            return ScheduledWorldEvent(
                id = id,
                triggerAbsoluteMinute = o.optInt("triggerAbsoluteMinute", 0),
                title = o.optString("title"),
                description = o.optString("description"),
                effects = effs,
                interrupts = o.optBoolean("interrupts", true),
                fired = o.optBoolean("fired", false)
            )
        }
    }
}

/**
 * Unified counter state for both timed decay/growth (e.g. alert dropping -1 every 30m)
 * and Episode Skeleton resource/progress counters (e.g. gateIntegrity, supplies, morale).
 */
data class WorldCounterState(
    val key: String,
    val label: String = key,
    val value: Int = 0,
    val min: Int = 0,
    val max: Int = 100,
    val deltaPerInterval: Int = 0,
    val intervalMinutes: Int = 0,
    val lastTickAbsoluteMinute: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key)
        put("label", label)
        put("value", value)
        put("min", min)
        put("max", max)
        put("deltaPerInterval", deltaPerInterval)
        put("intervalMinutes", intervalMinutes)
        put("lastTickAbsoluteMinute", lastTickAbsoluteMinute)
    }

    companion object {
        fun fromJson(o: JSONObject?): WorldCounterState? {
            if (o == null) return null
            val key = o.optString("key").trim()
            if (key.isBlank()) return null
            return WorldCounterState(
                key = key,
                label = o.optString("label", key),
                value = o.optInt("value", 0),
                min = o.optInt("min", 0),
                max = o.optInt("max", 100),
                deltaPerInterval = o.optInt("deltaPerInterval", 0),
                intervalMinutes = o.optInt("intervalMinutes", 0),
                lastTickAbsoluteMinute = o.optInt("lastTickAbsoluteMinute", 0)
            )
        }
    }
}

enum class RestPolicyMode {
    ALLOWED,
    DANGER_CHECK,
    DISALLOWED;

    companion object {
        fun parse(raw: String?): RestPolicyMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: DANGER_CHECK
    }
}

data class RestPolicy(
    val shortRestMode: RestPolicyMode = RestPolicyMode.DANGER_CHECK,
    val shortRestReason: String = "",
    val longRestMode: RestPolicyMode = RestPolicyMode.DANGER_CHECK,
    val longRestReason: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("shortRestMode", shortRestMode.name)
        if (shortRestReason.isNotBlank()) put("shortRestReason", shortRestReason)
        put("longRestMode", longRestMode.name)
        if (longRestReason.isNotBlank()) put("longRestReason", longRestReason)
    }

    companion object {
        fun fromJson(o: JSONObject?): RestPolicy {
            if (o == null) return RestPolicy()
            return RestPolicy(
                shortRestMode = RestPolicyMode.parse(o.optString("shortRestMode", RestPolicyMode.DANGER_CHECK.name)),
                shortRestReason = o.optString("shortRestReason"),
                longRestMode = RestPolicyMode.parse(o.optString("longRestMode", RestPolicyMode.DANGER_CHECK.name)),
                longRestReason = o.optString("longRestReason")
            )
        }
    }
}

data class RestEligibility(
    val allowed: Boolean,
    val mode: RestPolicyMode = RestPolicyMode.ALLOWED,
    val blockReason: String = ""
)

/**
 * Pure clock helpers and JSON codecs for [StoryStateEntity.flags].
 * All persistence mutations MUST happen inside [StoryRepository.updateStateFlags]
 * (which holds the per-campaign Mutex) to prevent concurrent read-modify-write overwrites.
 */
object WorldClockEngine {
    const val MINUTES_PER_DAY = 1440
    const val SHORT_REST_MINUTES = 60
    const val LONG_REST_MINUTES = 480
    const val LONG_REST_COOLDOWN_MINUTES = 1440
    const val MAX_WAIT_MINUTES = 480

    const val KEY_REST_POLICY = "restPolicy"
    const val KEY_SCHEDULED_EVENTS = "scheduledEvents"
    const val KEY_WORLD_COUNTERS = "worldCounters"
    const val KEY_LAST_LONG_REST_ABS = "lastLongRestAbsoluteMinute"
    const val KEY_PASSED_ROLLS = "passedRolls"

    fun absoluteMinute(day: Int, minuteOfDay: Int): Int =
        ((day.coerceAtLeast(1) - 1) * MINUTES_PER_DAY) + minuteOfDay.coerceIn(0, MINUTES_PER_DAY - 1)

    fun dayAndMinuteFromAbsolute(absMinute: Int): Pair<Int, Int> {
        val safe = absMinute.coerceAtLeast(0)
        val day = (safe / MINUTES_PER_DAY) + 1
        val minute = safe % MINUTES_PER_DAY
        return day to minute
    }

    /**
     * Pure time-of-day atmospheric descriptor derived strictly from [minuteOfDay] (0..1439)
     * so Gemma gets grounded lighting/time cues without tracking time itself.
     */
    fun phaseDescriptor(minuteOfDay: Int): String {
        val m = ((minuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        return when (m) {
            in 0 until 240 -> "deep midnight, quiet shadows"
            in 240 until 360 -> "predawn, pale mist"
            in 360 until 540 -> "early morning, fresh light"
            in 540 until 720 -> "late morning, bright sun"
            in 720 until 900 -> "midday, high sun"
            in 900 until 1080 -> "late afternoon, lengthening shadows"
            in 1080 until 1200 -> "dusk, lanterns lighting"
            else -> "late evening, torches lit"
        }
    }

    /**
     * Parses a target phase name ("dawn", "morning", "noon", "dusk", "evening", "midnight")
     * into minutes from [currentMinuteOfDay], clamped to 1..[MAX_WAIT_MINUTES].
     */
    fun minutesUntilPhase(currentMinuteOfDay: Int, phaseName: String): Int? {
        val targetMinute = when (phaseName.trim().lowercase()) {
            "dawn", "sunrise" -> 360        // 6:00 AM
            "morning" -> 480                // 8:00 AM
            "noon", "midday" -> 720         // 12:00 PM
            "afternoon" -> 900              // 3:00 PM
            "dusk", "sunset", "evening" -> 1080 // 6:00 PM
            "night" -> 1260                 // 9:00 PM
            "midnight" -> 0                 // 12:00 AM
            else -> return null
        }
        val cur = ((currentMinuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        val rawDiff = if (targetMinute > cur) targetMinute - cur else (MINUTES_PER_DAY - cur) + targetMinute
        return rawDiff.coerceIn(1, MAX_WAIT_MINUTES)
    }

    fun formatDuration(minutes: Int): String {
        val m = minutes.coerceAtLeast(0)
        val h = m / 60
        val rem = m % 60
        return when {
            h > 0 && rem > 0 -> "${h}h ${rem}m"
            h > 0 -> if (h == 1) "1 hour" else "$h hours"
            else -> if (rem == 1) "1 minute" else "$rem minutes"
        }
    }

    // ---- Flags JSON codecs (always call inside StoryRepository.updateStateFlags for writes) ----

    fun getRestPolicy(flagsObj: JSONObject): RestPolicy {
        if (flagsObj.has(KEY_REST_POLICY)) {
            return RestPolicy.fromJson(flagsObj.optJSONObject(KEY_REST_POLICY))
        }
        // Legacy noRest flag compatibility
        if (flagsObj.optBoolean("noRest", false)) {
            return RestPolicy(
                shortRestMode = RestPolicyMode.DISALLOWED,
                shortRestReason = "There is no time to rest right now.",
                longRestMode = RestPolicyMode.DISALLOWED,
                longRestReason = "There is no time to rest right now."
            )
        }
        return RestPolicy()
    }

    fun setRestPolicy(flagsObj: JSONObject, policy: RestPolicy) {
        flagsObj.put(KEY_REST_POLICY, policy.toJson())
    }

    fun getScheduledEvents(flagsObj: JSONObject): MutableList<ScheduledWorldEvent> {
        val out = mutableListOf<ScheduledWorldEvent>()
        val arr = flagsObj.optJSONArray(KEY_SCHEDULED_EVENTS) ?: return out
        for (i in 0 until arr.length()) {
            ScheduledWorldEvent.fromJson(arr.optJSONObject(i))?.let { out.add(it) }
        }
        return out
    }

    fun setScheduledEvents(flagsObj: JSONObject, events: List<ScheduledWorldEvent>) {
        flagsObj.put(KEY_SCHEDULED_EVENTS, JSONArray(events.map { it.toJson() }))
    }

    fun getWorldCounters(flagsObj: JSONObject): MutableList<WorldCounterState> {
        val out = mutableListOf<WorldCounterState>()
        val arr = flagsObj.optJSONArray(KEY_WORLD_COUNTERS) ?: return out
        for (i in 0 until arr.length()) {
            WorldCounterState.fromJson(arr.optJSONObject(i))?.let { out.add(it) }
        }
        return out
    }

    fun setWorldCounters(flagsObj: JSONObject, counters: List<WorldCounterState>) {
        flagsObj.put(KEY_WORLD_COUNTERS, JSONArray(counters.map { it.toJson() }))
    }

    fun getLastLongRestAbsoluteMinute(flagsObj: JSONObject): Int =
        flagsObj.optInt(KEY_LAST_LONG_REST_ABS, -LONG_REST_COOLDOWN_MINUTES)

    fun setLastLongRestAbsoluteMinute(flagsObj: JSONObject, absMinute: Int) {
        flagsObj.put(KEY_LAST_LONG_REST_ABS, absMinute)
    }

    fun getPassedRolls(flagsObj: JSONObject): Set<String> {
        val out = LinkedHashSet<String>()
        val arr = flagsObj.optJSONArray(KEY_PASSED_ROLLS)
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotBlank()) out.add(s)
            }
        }
        return out
    }

    fun addPassedRoll(flagsObj: JSONObject, rollKey: String) {
        val clean = rollKey.trim()
        if (clean.isBlank()) return
        val existing = getPassedRolls(flagsObj).toMutableSet()
        if (existing.add(clean)) {
            flagsObj.put(KEY_PASSED_ROLLS, JSONArray(existing.toList()))
        }
    }

    /**
     * Pure time-of-day phase matcher for [WorldConditionKind.TIME_PHASE].
     * Supports "midnight", "predawn", "dawn", "morning", "midday"/"noon", "afternoon", "dusk", "evening", "night".
     */
    fun phaseMatches(minuteOfDay: Int, expectedPhase: String): Boolean {
        val m = ((minuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        return when (expectedPhase.trim().lowercase()) {
            "midnight" -> m in 0 until 240
            "predawn" -> m in 240 until 360
            "dawn", "sunrise" -> m in 300 until 450
            "morning" -> m in 360 until 720
            "midday", "noon" -> m in 720 until 900
            "afternoon" -> m in 900 until 1080
            "dusk", "sunset" -> m in 1080 until 1200
            "evening" -> m in 1080 until 1440
            "night" -> m >= 1200 || m < 360
            else -> phaseDescriptor(m).contains(expectedPhase.trim(), ignoreCase = true)
        }
    }

    /**
     * Evaluates a single [WorldConditionSpec] against [ctx].
     */
    fun evaluateCondition(spec: WorldConditionSpec, ctx: WorldConditionContext): Boolean {
        val targetNorm = spec.target.trim()
        val rawMatch = when (spec.kind) {
            WorldConditionKind.CLUE_FOUND -> {
                targetNorm.isNotBlank() && ctx.foundClues.any { it.equals(targetNorm, ignoreCase = true) }
            }
            WorldConditionKind.COUNTER_AT_LEAST -> {
                val c = ctx.counters.firstOrNull { it.key.equals(targetNorm, ignoreCase = true) }
                (c?.value ?: 0) >= spec.threshold
            }
            WorldConditionKind.COUNTER_AT_MOST -> {
                val c = ctx.counters.firstOrNull { it.key.equals(targetNorm, ignoreCase = true) }
                (c?.value ?: 0) <= spec.threshold
            }
            WorldConditionKind.TIME_PHASE -> {
                val phase = spec.value.ifBlank { targetNorm }
                phase.isNotBlank() && phaseMatches(ctx.minuteOfDay, phase)
            }
            WorldConditionKind.NPC_ATTITUDE_AT_LEAST -> {
                val att = ctx.npcAttitudes.entries.firstOrNull { it.key.equals(targetNorm, ignoreCase = true) }?.value
                att != null && att >= spec.threshold
            }
            WorldConditionKind.NPC_ATTITUDE_AT_MOST -> {
                val att = ctx.npcAttitudes.entries.firstOrNull { it.key.equals(targetNorm, ignoreCase = true) }?.value
                att != null && att <= spec.threshold
            }
            WorldConditionKind.LOCATION_ENTERED -> {
                targetNorm.isNotBlank() && (
                    ctx.currentLocationId.equals(targetNorm, ignoreCase = true) ||
                        ctx.visitedLocations.any { it.equals(targetNorm, ignoreCase = true) }
                    )
            }
            WorldConditionKind.AT_LOCATION -> {
                targetNorm.isNotBlank() && ctx.currentLocationId.equals(targetNorm, ignoreCase = true)
            }
            WorldConditionKind.ITEM_HELD -> {
                val minQty = spec.threshold.coerceAtLeast(1)
                val qty = ctx.heldItems.entries.firstOrNull { it.key.equals(targetNorm, ignoreCase = true) }?.value ?: 0
                targetNorm.isNotBlank() && qty >= minQty
            }
            WorldConditionKind.ROLL_PASSED -> {
                targetNorm.isNotBlank() && ctx.passedRolls.any { it.equals(targetNorm, ignoreCase = true) }
            }
            WorldConditionKind.STAGE_IS -> {
                val expected = spec.value.ifBlank { targetNorm }.trim()
                expected.isNotBlank() && ctx.stage.equals(expected, ignoreCase = true)
            }
            WorldConditionKind.FLAG_SET -> {
                val actual = ctx.flags.entries.firstOrNull { it.key.equals(targetNorm, ignoreCase = true) }?.value
                val expected = spec.value.trim()
                if (expected.isBlank()) {
                    actual != null && !actual.equals("false", ignoreCase = true) && actual.isNotBlank()
                } else {
                    actual != null && actual.equals(expected, ignoreCase = true)
                }
            }
            WorldConditionKind.NPC_STATE_IS -> {
                val actual = ctx.npcStates.entries.firstOrNull { it.key.equals(targetNorm, ignoreCase = true) }?.value
                val expected = spec.value.trim()
                actual != null && expected.isNotBlank() && actual.equals(expected, ignoreCase = true)
            }
            WorldConditionKind.NPC_AT_LOCATION -> {
                val actualLoc = ctx.npcLocations.entries.firstOrNull { it.key.equals(targetNorm, ignoreCase = true) }?.value
                val expectedLoc = spec.value.trim()
                actualLoc != null && expectedLoc.isNotBlank() && actualLoc.equals(expectedLoc, ignoreCase = true)
            }
            WorldConditionKind.UNKNOWN -> false
        }
        return if (spec.negate) !rawMatch else rawMatch
    }

    fun evaluateExpr(expr: ConditionExpr, ctx: WorldConditionContext): Boolean = when (expr) {
        is ConditionExpr.Leaf -> evaluateCondition(expr.spec, ctx)
        is ConditionExpr.AllOf -> expr.children.all { evaluateExpr(it, ctx) }
        is ConditionExpr.AnyOf -> expr.children.any { evaluateExpr(it, ctx) }
    }

    fun evaluateAllConditions(conditions: List<WorldConditionSpec>, ctx: WorldConditionContext): Boolean =
        conditions.all { evaluateCondition(it, ctx) }

    /**
     * Checks whether a Short or Long Rest is allowed under the active [RestPolicy]
     * and the 5e once-per-24-hours Long Rest rule.
     */
    fun checkRestEligibility(
        flagsObj: JSONObject,
        day: Int,
        minuteOfDay: Int,
        isLongRest: Boolean
    ): RestEligibility {
        val policy = getRestPolicy(flagsObj)
        val mode = if (isLongRest) policy.longRestMode else policy.shortRestMode
        val reason = if (isLongRest) policy.longRestReason else policy.shortRestReason
        if (mode == RestPolicyMode.DISALLOWED) {
            return RestEligibility(
                allowed = false,
                mode = mode,
                blockReason = reason.ifBlank {
                    if (isLongRest) "You cannot take a long rest here right now." else "You cannot take a short rest here right now."
                }
            )
        }
        if (isLongRest) {
            val nowAbs = absoluteMinute(day, minuteOfDay)
            val lastLongAbs = getLastLongRestAbsoluteMinute(flagsObj)
            val elapsed = nowAbs - lastLongAbs
            if (elapsed < LONG_REST_COOLDOWN_MINUTES) {
                val remaining = (LONG_REST_COOLDOWN_MINUTES - elapsed).coerceAtLeast(1)
                return RestEligibility(
                    allowed = false,
                    mode = mode,
                    blockReason = "You already benefited from a long rest within the last 24 hours — wait ${formatDuration(remaining)} before taking another."
                )
            }
        }
        return RestEligibility(allowed = true, mode = mode)
    }

    /**
     * Advances every timed [WorldCounterState] up to [targetAbsMinute], returning updated counters
     * and human-readable change notes.
     */
    fun advanceTimedCounters(
        counters: List<WorldCounterState>,
        targetAbsMinute: Int
    ): Pair<List<WorldCounterState>, List<String>> {
        val notes = mutableListOf<String>()
        val updated = counters.map { c ->
            if (c.intervalMinutes <= 0 || c.deltaPerInterval == 0) {
                c
            } else {
                val baseTick = if (c.lastTickAbsoluteMinute <= 0 && targetAbsMinute > c.intervalMinutes) {
                    c.lastTickAbsoluteMinute
                } else c.lastTickAbsoluteMinute
                val elapsed = (targetAbsMinute - baseTick).coerceAtLeast(0)
                val intervals = elapsed / c.intervalMinutes
                if (intervals <= 0) {
                    c
                } else {
                    val nextVal = (c.value + intervals * c.deltaPerInterval).coerceIn(c.min, c.max)
                    val nextTick = baseTick + intervals * c.intervalMinutes
                    if (nextVal != c.value) {
                        val verb = if (nextVal < c.value) "dropped" else "rose"
                        notes.add("${c.label} $verb from ${c.value} to $nextVal.")
                    }
                    c.copy(value = nextVal, lastTickAbsoluteMinute = nextTick)
                }
            }
        }
        return updated to notes
    }

    /**
     * Danger-based interruption probability per rest/wait check when [RestPolicyMode.DANGER_CHECK] is active.
     * Safe settlements (dangerLevel <= 0) have 0% interruption chance.
     */
    fun dangerInterruptionChance(dangerLevel: Int, durationMinutes: Int): Double {
        if (dangerLevel <= 0 || durationMinutes <= 0) return 0.0
        val base = when (dangerLevel) {
            1 -> 0.12
            2 -> 0.25
            3 -> 0.40
            else -> 0.55
        }
        // Longer rests/waits scale modestly up to 1.4x
        val scale = when {
            durationMinutes >= 360 -> 1.35
            durationMinutes >= 120 -> 1.15
            else -> 1.0
        }
        return (base * scale).coerceIn(0.0, 0.85)
    }

    /**
     * Rolls whether a rest/wait in a dangerous location is interrupted, returning the minute offset
     * (1..durationMinutes-1) at which the ambush occurs, or null if uninterrupted.
     */
    fun rollDangerInterruptionMinute(
        dangerLevel: Int,
        durationMinutes: Int,
        random: Random = Random.Default
    ): Int? {
        val chance = dangerInterruptionChance(dangerLevel, durationMinutes)
        if (chance <= 0.0 || durationMinutes < 10) return null
        if (random.nextDouble() >= chance) return null
        val minOffset = (durationMinutes / 4).coerceAtLeast(5)
        val maxOffset = ((durationMinutes * 3) / 4).coerceAtLeast(minOffset + 1).coerceAtMost(durationMinutes - 1)
        return random.nextInt(minOffset, maxOffset + 1)
    }

    // ---- Chat Rest / Wait Intent Parser with strict negation & question guards ----

    private val NEGATION_OR_QUESTION_REGEX = Regex(
        "\\b(don'?t|do\\s+not|doesn'?t|didn'?t|won'?t|wouldn'?t|can'?t|cannot|shouldn'?t|never|no\\s+rest|not\\s+yet|rather\\s+not|refuse|instead\\s+of|before\\s+we|without\\s+(?:resting|waiting)|skip\\s+(?:resting|waiting)|should\\s+we|can\\s+we|could\\s+we|want\\s+to\\s+ask|ask\\s+about)\\b",
        RegexOption.IGNORE_CASE
    )

    private val LONG_REST_CHAT_REGEX = Regex(
        "\\b(take\\s+a\\s+long\\s+rest|long\\s+rest|make\\s+camp|set\\s+up\\s+camp|sleep\\s+(?:for\\s+the\\s+night|until\\s+(?:morning|dawn))|rest\\s+for\\s+the\\s+night|camp\\s+for\\s+the\\s+night)\\b",
        RegexOption.IGNORE_CASE
    )

    private val SHORT_REST_CHAT_REGEX = Regex(
        "\\b(take\\s+a\\s+short\\s+rest|short\\s+rest|catch\\s+my\\s+breath\\s+for\\s+an\\s+hour|rest\\s+for\\s+an\\s+hour)\\b",
        RegexOption.IGNORE_CASE
    )

    private val WAIT_DURATION_REGEX = Regex(
        "\\b(?:wait|pass\\s+time|bide\\s+my\\s+time|hold\\s+position)\\s+(?:for\\s+)?(\\d+)\\s*(h|hr|hrs|hour|hours|m|min|mins|minute|minutes)\\b",
        RegexOption.IGNORE_CASE
    )

    private val WAIT_UNTIL_PHASE_REGEX = Regex(
        "\\b(?:wait|pass\\s+time|stay\\s+put)\\s+(?:until|till|for)\\s+(?:the\\s+)?(dawn|sunrise|morning|noon|midday|afternoon|dusk|sunset|evening|night|midnight)\\b",
        RegexOption.IGNORE_CASE
    )

    sealed class ParsedChatTimeAction {
        data object ShortRest : ParsedChatTimeAction()
        data object LongRest : ParsedChatTimeAction()
        data class Wait(val minutes: Int, val label: String) : ParsedChatTimeAction()
    }

    /**
     * Returns true if [input] is phrased as a question or contains a negation/refusal
     * (e.g. "I won't release her", "I don't want to take a long rest", "Should we accuse him?").
     */
    fun isNegatedOrQuestion(input: String): Boolean {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return false
        if (trimmed.endsWith("?")) return true
        return NEGATION_OR_QUESTION_REGEX.containsMatchIn(trimmed)
    }

    /**
     * Parses explicit player chat rest/wait commands while rejecting questions and negated statements
     * (e.g. "I don't want to take a long rest", "Should we take a short rest?").
     */
    fun parseChatRestOrWait(input: String, currentMinuteOfDay: Int): ParsedChatTimeAction? {
        val trimmed = input.trim()
        if (trimmed.isBlank() || isNegatedOrQuestion(trimmed)) return null

        if (LONG_REST_CHAT_REGEX.containsMatchIn(trimmed)) {
            return ParsedChatTimeAction.LongRest
        }
        if (SHORT_REST_CHAT_REGEX.containsMatchIn(trimmed)) {
            return ParsedChatTimeAction.ShortRest
        }
        val durMatch = WAIT_DURATION_REGEX.find(trimmed)
        if (durMatch != null) {
            val rawNum = durMatch.groupValues[1].toIntOrNull() ?: return null
            val unit = durMatch.groupValues[2].lowercase()
            val rawMinutes = if (unit.startsWith("h")) rawNum * 60 else rawNum
            val clamped = rawMinutes.coerceIn(1, MAX_WAIT_MINUTES)
            return ParsedChatTimeAction.Wait(clamped, formatDuration(clamped))
        }
        val phaseMatch = WAIT_UNTIL_PHASE_REGEX.find(trimmed)
        if (phaseMatch != null) {
            val phase = phaseMatch.groupValues[1].lowercase()
            val mins = minutesUntilPhase(currentMinuteOfDay, phase) ?: return null
            return ParsedChatTimeAction.Wait(mins, "until $phase (${formatDuration(mins)})")
        }
        return null
    }
}
