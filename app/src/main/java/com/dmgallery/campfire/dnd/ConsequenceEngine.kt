package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.*
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Deterministic Consequence Engine (Phase B).
 *
 * Pure rules/formulas for:
 * - Event types and magnitudes (zero dead types; every type has a live producer)
 * - Target classification from committed Room state (never Gemma prose labels)
 * - False-positive filtering (questions, quotations, negations)
 * - Attitude, faction standing, and settlement attitude deltas + clamping
 * - Faction standing pricing (anchored to base catalog cost; sell price never inflates)
 * - Immediate deterministic reactions (flee, call guards, intervene, confront, refuse service, aid)
 * - Rivalry promotion (requires >= 2 distinct friction events + friction >= 3 + attitude <= -2)
 * - Non-permanent event decay thresholds (mag 1 -> 3d, mag 2 -> 7d, mag 3 / permanent -> never)
 * - Knowledge-scoped NPC event memory (target, witness, public settlement event, or gossiped only)
 */
object ConsequenceEngine {

    const val ATTITUDE_MIN = -10
    const val ATTITUDE_MAX = 10
    const val STANDING_MIN = -10
    const val STANDING_MAX = 10
    const val SETTLEMENT_ATTITUDE_MIN = -10
    const val SETTLEMENT_ATTITUDE_MAX = 10

    const val RIVAL_PROMOTION_DISTINCT_EVENTS = 2
    const val RIVAL_PROMOTION_MIN_FRICTION = 3
    const val RIVAL_PROMOTION_MAX_ATTITUDE = -2
    const val RIVAL_ACTION_COOLDOWN_DAYS = 3

    const val DECAY_DAYS_MAG_1 = 3
    const val DECAY_DAYS_MAG_2 = 7

    const val FACTION_HOSTILE_THRESHOLD = -4
    const val FACTION_REFUSE_SERVICE_THRESHOLD = -6
    const val FACTION_UNFRIENDLY_THRESHOLD = -2
    const val FACTION_FRIENDLY_THRESHOLD = 2
    const val FACTION_ALLIED_THRESHOLD = 4
    const val FACTION_WITHDRAWN_RECOVERY_THRESHOLD = -1
    const val FACTION_AMBUSH_COOLDOWN_DAYS = 2

    const val QUEST_DECLINE_COOLDOWN_DAYS = 2

    // Anti-farming caps for repeatable PAYMENT / ITEM_GIVEN / HELP_NPC
    const val REPEATABLE_GIFT_DAILY_CAP = 1
    const val REPEATABLE_GIFT_LIFETIME_CAP = 2

    val NON_CONSEQUENCE_EVENT_TYPES: Set<String> = setOf(
        "TIME_ADVANCE",
        "TIME_INTERRUPTED",
        "OOC"
    )

    val PUBLIC_SETTLEMENT_EVENT_TYPES: Set<String> = setOf(
        ConsequenceEventType.SAVE_SETTLEMENT.name,
        ConsequenceEventType.HARM_SETTLEMENT.name,
        ConsequenceEventType.RIVAL_PROMOTED.name
    )

    enum class ConsequenceEventType(
        val defaultMagnitude: Int,
        val defaultPermanent: Boolean
    ) {
        ATTACK_INNOCENT(2, false),
        KILL_INNOCENT(3, true),
        ATTACK_HOSTILE(1, false),
        THEFT(2, false),
        THREAT_OR_INTIMIDATION(1, false),
        BETRAYAL(3, true),
        HELP_NPC(1, false),
        SAVE_SETTLEMENT(3, true),
        HARM_SETTLEMENT(3, true),
        QUEST_OFFERED(1, false),
        QUEST_ACCEPTED(1, false),
        QUEST_DECLINED(1, false),
        QUEST_COMPLETED(2, false),
        QUEST_FAILED(2, false),
        TRADE_BUY(1, false),
        TRADE_SELL(1, false),
        PAYMENT(1, false),
        ITEM_GIVEN(1, false),
        SOCIAL_SHIFT(1, false),
        RIVAL_PROMOTED(3, true),
        RIVAL_ACTION(2, false);

        companion object {
            fun parseOrNull(raw: String): ConsequenceEventType? =
                entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
        }
    }

    enum class TargetClassification {
        INNOCENT,
        HOSTILE_OR_SELF_DEFENSE
    }

    enum class FactionStandingTier(val label: String, val buyMultiplier: Double) {
        HOSTILE("hostile", 1.50),
        UNFRIENDLY("unfriendly", 1.25),
        NEUTRAL("neutral", 1.00),
        FRIENDLY("friendly", 0.90),
        ALLIED("allied", 0.75);

        companion object {
            fun fromStanding(standing: Int): FactionStandingTier = when {
                standing <= FACTION_HOSTILE_THRESHOLD -> HOSTILE
                standing <= FACTION_UNFRIENDLY_THRESHOLD -> UNFRIENDLY
                standing >= FACTION_ALLIED_THRESHOLD -> ALLIED
                standing >= FACTION_FRIENDLY_THRESHOLD -> FRIENDLY
                else -> NEUTRAL
            }
        }
    }

    enum class ImmediateReactionKind {
        FLEE,
        CALL_GUARDS,
        INTERVENE,
        CONFRONT,
        REFUSE_SERVICE,
        CHEER_OR_AID
    }

    data class ImmediateReaction(
        val npcId: String,
        val npcName: String,
        val kind: ImmediateReactionKind,
        val summary: String
    )

    data class ConsequenceSpec(
        val type: ConsequenceEventType,
        val summary: String,
        val actorId: String = "PLAYER",
        val targetNpcId: String = "",
        val targetFactionId: String = "",
        val targetSettlementId: String = "",
        val locationId: String = "",
        val explicitWitnessIds: List<String>? = null, // null = auto-collect awake listeners at locationId
        val magnitude: Int = type.defaultMagnitude,
        val permanent: Boolean = type.defaultPermanent,
        val explicitTargetAttitudeDelta: Int? = null,
        val explicitFactionDelta: Int? = null,
        val explicitSettlementDelta: Int? = null,
        val idempotencyKey: String = "",
        val source: String = "APP",
        val countAsFriction: Boolean = true,
        val allowWitnesses: Boolean = true
    )

    data class AppliedDeltas(
        val npcDeltas: Map<String, Int> = emptyMap(),
        val factionDeltas: Map<String, Int> = emptyMap(),
        val settlementDeltas: Map<String, Int> = emptyMap(),
        val reversedNpcDeltas: Map<String, Int> = emptyMap()
    ) {
        fun toJsonString(): String = JSONObject().apply {
            if (npcDeltas.isNotEmpty()) {
                val obj = JSONObject()
                npcDeltas.forEach { (k, v) -> if (v != 0) obj.put(k, v) }
                if (obj.length() > 0) put("npc", obj)
            }
            if (factionDeltas.isNotEmpty()) {
                val obj = JSONObject()
                factionDeltas.forEach { (k, v) -> if (v != 0) obj.put(k, v) }
                if (obj.length() > 0) put("faction", obj)
            }
            if (settlementDeltas.isNotEmpty()) {
                val obj = JSONObject()
                settlementDeltas.forEach { (k, v) -> if (v != 0) obj.put(k, v) }
                if (obj.length() > 0) put("settlement", obj)
            }
            if (reversedNpcDeltas.isNotEmpty()) {
                val obj = JSONObject()
                reversedNpcDeltas.forEach { (k, v) -> if (v != 0) obj.put(k, v) }
                if (obj.length() > 0) put("reversedNpc", obj)
            }
        }.toString()

        companion object {
            fun fromJsonString(raw: String): AppliedDeltas {
                val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return AppliedDeltas()
                fun parseMap(key: String): Map<String, Int> {
                    val m = obj.optJSONObject(key) ?: return emptyMap()
                    val out = LinkedHashMap<String, Int>()
                    val keys = m.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = m.optInt(k, 0)
                        if (k.isNotBlank() && v != 0) out[k] = v
                    }
                    return out
                }
                return AppliedDeltas(
                    npcDeltas = parseMap("npc"),
                    factionDeltas = parseMap("faction"),
                    settlementDeltas = parseMap("settlement"),
                    reversedNpcDeltas = parseMap("reversedNpc")
                )
            }
        }
    }

    data class ConsequenceRecordResult(
        val recorded: Boolean,
        val deduplicated: Boolean = false,
        val event: StoryEventEntity? = null,
        val appliedDeltas: AppliedDeltas = AppliedDeltas(),
        val immediateReactions: List<ImmediateReaction> = emptyList(),
        val newlyPromotedRival: RivalRecord? = null,
        val withdrawnQuestTitles: List<String> = emptyList(),
        val restoredQuestTitles: List<String> = emptyList(),
        val worldFactsAdded: List<String> = emptyList()
    ) {
        fun formatReactionsForNarrator(): String {
            if (immediateReactions.isEmpty()) return ""
            return immediateReactions.joinToString(" ") { it.summary }
        }
    }

    data class RivalRecord(
        val npcId: String,
        val npcName: String,
        val factionId: String = "",
        val frictionScore: Int = 0,
        val distinctEventIds: List<String> = emptyList(),
        val promoted: Boolean = false,
        val promotedDay: Int = 0,
        val escalationStage: Int = 0,
        val lastActionDay: Int = 0,
        val scheduledEventId: String = "",
        val resolved: Boolean = false
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("npcId", npcId)
            put("npcName", npcName)
            if (factionId.isNotBlank()) put("factionId", factionId)
            put("frictionScore", frictionScore)
            put("distinctEventIds", JSONArray(distinctEventIds))
            if (promoted) put("promoted", true)
            if (promotedDay > 0) put("promotedDay", promotedDay)
            if (escalationStage > 0) put("escalationStage", escalationStage)
            if (lastActionDay > 0) put("lastActionDay", lastActionDay)
            if (scheduledEventId.isNotBlank()) put("scheduledEventId", scheduledEventId)
            if (resolved) put("resolved", true)
        }

        companion object {
            fun fromJson(o: JSONObject?): RivalRecord? {
                if (o == null) return null
                val npcId = o.optString("npcId").trim()
                if (npcId.isBlank()) return null
                val arr = o.optJSONArray("distinctEventIds") ?: JSONArray()
                val evIds = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
                return RivalRecord(
                    npcId = npcId,
                    npcName = o.optString("npcName").trim(),
                    factionId = o.optString("factionId").trim(),
                    frictionScore = o.optInt("frictionScore", 0),
                    distinctEventIds = evIds,
                    promoted = o.optBoolean("promoted", false),
                    promotedDay = o.optInt("promotedDay", 0),
                    escalationStage = o.optInt("escalationStage", 0),
                    lastActionDay = o.optInt("lastActionDay", 0),
                    scheduledEventId = o.optString("scheduledEventId").trim(),
                    resolved = o.optBoolean("resolved", false)
                )
            }
        }
    }

    // ── False-positive guards ────────────────────────────────────────────────

    private val QUESTION_OR_HYPOTHETICAL_REGEX = Regex(
        "\\?|\\b(what\\s+if|would\\s+you|could\\s+i|should\\s+i|what\\s+happens\\s+if|do\\s+you\\s+think)\\b",
        RegexOption.IGNORE_CASE
    )

    private val NEGATION_ACTION_REGEX = Regex(
        "\\b(don'?t|do\\s+not|won'?t|will\\s+not|never|refuse\\s+to|would\\s+never|not\\s+going\\s+to|instead\\s+of)\\b",
        RegexOption.IGNORE_CASE
    )

    private val QUOTED_REPORT_REGEX = Regex(
        "\\b(he|she|they|someone|someone\\s+else)\\s+(said|told|claimed|threatened|stole|attacked|killed|betrayed)\\b",
        RegexOption.IGNORE_CASE
    )

    fun isHypotheticalOrNegated(input: String): Boolean {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return true
        if (QUESTION_OR_HYPOTHETICAL_REGEX.containsMatchIn(trimmed)) return true
        if (NEGATION_ACTION_REGEX.containsMatchIn(trimmed)) return true
        if (QUOTED_REPORT_REGEX.containsMatchIn(trimmed)) return true
        return false
    }

    private val HOSTILE_ROLE_MARKERS = listOf(
        "bandit", "raider", "brigand", "marauder", "assassin", "cultist",
        "thug", "cutthroat", "slaver", "corsair", "pirate raider", "monster", "beast", "goblin", "orc"
    )

    private val GUARD_ROLE_MARKERS = listOf(
        "guard", "watch", "soldier", "captain", "marshal", "constable", "knight",
        "warden", "sentinel", "enforcer", "officer", "militia", "sheriff", "patrol"
    )

    private val TIMID_ROLE_MARKERS = listOf(
        "elder", "old ", "child", "clerk", "scribe", "scholar", "baker", "peasant",
        "villager", "civilian", "citizen", "healer", "herbalist", "farmer", "widow", "innkeeper", "patron", "bystander"
    )

    /**
     * Classifies an attack target strictly from committed Room state.
     * - Unnamed/unlinked monsters (`targetNpc == null`) are HOSTILE_OR_SELF_DEFENSE.
     * - Detained/surrendered NPCs (`status == "DETAINED"`) are always INNOCENT.
     * - Active self-defense, ambushes, already-hostile NPCs (`attitude <= -4`), hostile-faction NPCs (`standing <= -4`),
     *   or hostile-role NPCs (`attitude <= -2`) are HOSTILE_OR_SELF_DEFENSE.
     * - All other live NPCs are INNOCENT.
     */
    fun classifyAttackTarget(
        targetNpc: NpcEntity?,
        targetFactionStanding: Int? = null,
        enemyInitiatedFirst: Boolean = false,
        isAmbushOrRoadEncounter: Boolean = false,
        hasActiveHostileRelation: Boolean = false
    ): TargetClassification {
        if (targetNpc == null) return TargetClassification.HOSTILE_OR_SELF_DEFENSE
        if (targetNpc.status.equals("DETAINED", ignoreCase = true)) {
            return TargetClassification.INNOCENT
        }
        if (enemyInitiatedFirst || isAmbushOrRoadEncounter || hasActiveHostileRelation) {
            return TargetClassification.HOSTILE_OR_SELF_DEFENSE
        }
        if (targetNpc.attitude <= FACTION_HOSTILE_THRESHOLD) {
            return TargetClassification.HOSTILE_OR_SELF_DEFENSE
        }
        if (targetFactionStanding != null && targetFactionStanding <= FACTION_HOSTILE_THRESHOLD) {
            return TargetClassification.HOSTILE_OR_SELF_DEFENSE
        }
        val roleLower = targetNpc.role.lowercase()
        if (targetNpc.attitude <= -2 && HOSTILE_ROLE_MARKERS.any { roleLower.contains(it) }) {
            return TargetClassification.HOSTILE_OR_SELF_DEFENSE
        }
        return TargetClassification.INNOCENT
    }

    // ── Pricing & Faction Tier formulas ──────────────────────────────────────

    fun effectiveBuyPrice(baseCostGp: Int, factionStanding: Int): Int {
        val base = baseCostGp.coerceAtLeast(1)
        val mult = FactionStandingPolicy.buyMultiplierFor(factionStanding)
        return (base * mult).roundToInt().coerceAtLeast(1)
    }

    fun deterministicSellPrice(baseCostGp: Int): Int =
        if (baseCostGp > 0) (baseCostGp / 2).coerceAtLeast(1) else 1

    fun settlementAttitudeLabel(score: Int): String = when {
        score <= -4 -> "hostile"
        score <= -2 -> "unfriendly"
        score >= 4 -> "devoted"
        score >= 2 -> "welcoming"
        else -> "neutral"
    }

    // ── Base delta tables ────────────────────────────────────────────────────

    data class BaseDeltaProfile(
        val targetNpcDelta: Int = 0,
        val witnessNpcDelta: Int = 0,
        val factionDelta: Int = 0,
        val settlementDelta: Int = 0,
        val frictionPoints: Int = 0
    )

    fun baseDeltasFor(type: ConsequenceEventType): BaseDeltaProfile = when (type) {
        ConsequenceEventType.ATTACK_INNOCENT -> BaseDeltaProfile(
            targetNpcDelta = -4,
            witnessNpcDelta = -3,
            factionDelta = -2,
            settlementDelta = -2,
            frictionPoints = 2
        )
        ConsequenceEventType.KILL_INNOCENT -> BaseDeltaProfile(
            targetNpcDelta = -10,
            witnessNpcDelta = -5,
            factionDelta = -4,
            settlementDelta = -3,
            frictionPoints = 2
        )
        ConsequenceEventType.ATTACK_HOSTILE -> BaseDeltaProfile(
            targetNpcDelta = -2,
            witnessNpcDelta = 0,
            factionDelta = -1,
            settlementDelta = 0,
            frictionPoints = 1
        )
        ConsequenceEventType.THEFT -> BaseDeltaProfile(
            targetNpcDelta = -3,
            witnessNpcDelta = -2,
            factionDelta = -1,
            settlementDelta = -1,
            frictionPoints = 2
        )
        ConsequenceEventType.THREAT_OR_INTIMIDATION -> BaseDeltaProfile(
            targetNpcDelta = -2,
            witnessNpcDelta = -1,
            factionDelta = 0,
            settlementDelta = 0,
            frictionPoints = 1
        )
        ConsequenceEventType.BETRAYAL -> BaseDeltaProfile(
            targetNpcDelta = -4,
            witnessNpcDelta = -2,
            factionDelta = -3,
            settlementDelta = 0,
            frictionPoints = 2
        )
        ConsequenceEventType.HELP_NPC -> BaseDeltaProfile(
            targetNpcDelta = 2,
            witnessNpcDelta = 1,
            factionDelta = 1,
            settlementDelta = 0,
            frictionPoints = 0
        )
        ConsequenceEventType.SAVE_SETTLEMENT -> BaseDeltaProfile(
            targetNpcDelta = 2,
            witnessNpcDelta = 2,
            factionDelta = 2,
            settlementDelta = 3,
            frictionPoints = 0
        )
        ConsequenceEventType.HARM_SETTLEMENT -> BaseDeltaProfile(
            targetNpcDelta = -2,
            witnessNpcDelta = -2,
            factionDelta = -2,
            settlementDelta = -3,
            frictionPoints = 2
        )
        ConsequenceEventType.QUEST_OFFERED -> BaseDeltaProfile()
        ConsequenceEventType.QUEST_ACCEPTED -> BaseDeltaProfile(targetNpcDelta = 1)
        ConsequenceEventType.QUEST_DECLINED -> BaseDeltaProfile()
        ConsequenceEventType.QUEST_COMPLETED -> BaseDeltaProfile(
            targetNpcDelta = 2,
            witnessNpcDelta = 0,
            factionDelta = 2,
            settlementDelta = 1
        )
        ConsequenceEventType.QUEST_FAILED -> BaseDeltaProfile(
            targetNpcDelta = -2,
            witnessNpcDelta = 0,
            factionDelta = -1,
            settlementDelta = 0,
            frictionPoints = 1
        )
        ConsequenceEventType.TRADE_BUY -> BaseDeltaProfile()
        ConsequenceEventType.TRADE_SELL -> BaseDeltaProfile()
        ConsequenceEventType.PAYMENT -> BaseDeltaProfile(targetNpcDelta = 1)
        ConsequenceEventType.ITEM_GIVEN -> BaseDeltaProfile(targetNpcDelta = 1)
        ConsequenceEventType.SOCIAL_SHIFT -> BaseDeltaProfile()
        ConsequenceEventType.RIVAL_PROMOTED -> BaseDeltaProfile()
        ConsequenceEventType.RIVAL_ACTION -> BaseDeltaProfile()
    }

    fun isRepeatableGiftType(type: ConsequenceEventType): Boolean =
        type == ConsequenceEventType.PAYMENT ||
            type == ConsequenceEventType.ITEM_GIVEN ||
            type == ConsequenceEventType.HELP_NPC ||
            type == ConsequenceEventType.QUEST_ACCEPTED

    // ── Immediate reaction selector ──────────────────────────────────────────

    fun isGuardRole(npc: NpcEntity): Boolean {
        val text = "${npc.role} ${npc.name}".lowercase()
        return GUARD_ROLE_MARKERS.any { text.contains(it) }
    }

    fun isTimidRole(npc: NpcEntity): Boolean {
        val text = "${npc.role} ${npc.name} ${npc.personality}".lowercase()
        return TIMID_ROLE_MARKERS.any { text.contains(it) }
    }

    private fun merchantRefusalSummary(merchant: NpcEntity, witnessIndex: Int): String {
        val roleLow = merchant.role.lowercase()
        val variants = listOf(
            "${merchant.name} snaps the cashbox shut and refuses to serve you.",
            "${merchant.name} sweeps wares back behind the counter and cuts off all trade with you.",
            "${merchant.name} throws a cloth over the display and tells you to take your coin elsewhere.",
            "${merchant.name} locks the stall shutters and refuses to do business with you."
        )
        return when {
            roleLow.contains("arcane") || roleLow.contains("relic") || roleLow.contains("magic") || roleLow.contains("curio") ->
                "${merchant.name} seals the display case in a warded latch and refuses to trade with you."
            roleLow.contains("smith") || roleLow.contains("forge") || roleLow.contains("arm") || roleLow.contains("weapon") ->
                "${merchant.name} sets a heavy hammer across the counter and bars you from the forge."
            roleLow.contains("apoth") || roleLow.contains("herb") || roleLow.contains("alchem") ->
                "${merchant.name} pulls the vials out of reach and refuses to sell you a single tonic."
            else -> {
                val idx = kotlin.math.abs(merchant.id.hashCode() + witnessIndex) % variants.size
                variants[idx]
            }
        }
    }

    fun selectImmediateReactions(
        eventType: ConsequenceEventType,
        targetNpc: NpcEntity?,
        witnesses: List<NpcEntity>,
        merchantNpcIds: Set<String>,
        inSettlement: Boolean
    ): List<ImmediateReaction> {
        val reactions = mutableListOf<ImmediateReaction>()
        when (eventType) {
            ConsequenceEventType.ATTACK_INNOCENT, ConsequenceEventType.KILL_INNOCENT -> {
                if (targetNpc != null && targetNpc.id in merchantNpcIds && eventType != ConsequenceEventType.KILL_INNOCENT) {
                    reactions.add(
                        ImmediateReaction(
                            npcId = targetNpc.id,
                            npcName = targetNpc.name,
                            kind = ImmediateReactionKind.REFUSE_SERVICE,
                            summary = "${targetNpc.name} bars the counter and refuses to do business with you."
                        )
                    )
                }
                var merchantWitnessIdx = 0
                for (w in witnesses) {
                    when {
                        isGuardRole(w) -> reactions.add(
                            ImmediateReaction(
                                npcId = w.id,
                                npcName = w.name,
                                kind = ImmediateReactionKind.INTERVENE,
                                summary = "${w.name} steps in weapon drawn to stop you!"
                            )
                        )
                        w.id in merchantNpcIds -> {
                            reactions.add(
                                ImmediateReaction(
                                    npcId = w.id,
                                    npcName = w.name,
                                    kind = ImmediateReactionKind.REFUSE_SERVICE,
                                    summary = merchantRefusalSummary(w, merchantWitnessIdx++)
                                )
                            )
                            if (inSettlement) {
                                reactions.add(
                                    ImmediateReaction(
                                        npcId = w.id,
                                        npcName = w.name,
                                        kind = ImmediateReactionKind.CALL_GUARDS,
                                        summary = "${w.name} shouts for the local watch!"
                                    )
                                )
                            }
                        }
                        isTimidRole(w) -> {
                            reactions.add(
                                ImmediateReaction(
                                    npcId = w.id,
                                    npcName = w.name,
                                    kind = ImmediateReactionKind.FLEE,
                                    summary = "${w.name} panics and flees the scene!"
                                )
                            )
                            if (inSettlement) {
                                reactions.add(
                                    ImmediateReaction(
                                        npcId = w.id,
                                        npcName = w.name,
                                        kind = ImmediateReactionKind.CALL_GUARDS,
                                        summary = "${w.name} cries out for help as they run!"
                                    )
                                )
                            }
                        }
                        inSettlement -> reactions.add(
                            ImmediateReaction(
                                npcId = w.id,
                                npcName = w.name,
                                kind = ImmediateReactionKind.CALL_GUARDS,
                                summary = "${w.name} backs away and yells for the guards!"
                            )
                        )
                        else -> reactions.add(
                            ImmediateReaction(
                                npcId = w.id,
                                npcName = w.name,
                                kind = ImmediateReactionKind.FLEE,
                                summary = "${w.name} recoils and bolts for safety!"
                            )
                        )
                    }
                }
            }
            ConsequenceEventType.THEFT -> {
                if (targetNpc != null) {
                    if (targetNpc.id in merchantNpcIds) {
                        reactions.add(
                            ImmediateReaction(
                                npcId = targetNpc.id,
                                npcName = targetNpc.name,
                                kind = ImmediateReactionKind.REFUSE_SERVICE,
                                summary = "${targetNpc.name} catches your hand and refuses to trade with you."
                            )
                        )
                    }
                    if (inSettlement) {
                        reactions.add(
                            ImmediateReaction(
                                npcId = targetNpc.id,
                                npcName = targetNpc.name,
                                kind = ImmediateReactionKind.CALL_GUARDS,
                                summary = "${targetNpc.name} raises the alarm for the watch!"
                            )
                        )
                    } else {
                        reactions.add(
                            ImmediateReaction(
                                npcId = targetNpc.id,
                                npcName = targetNpc.name,
                                kind = ImmediateReactionKind.CONFRONT,
                                summary = "${targetNpc.name} confronts you over the theft."
                            )
                        )
                    }
                }
                for (w in witnesses) {
                    if (isGuardRole(w)) {
                        reactions.add(
                            ImmediateReaction(
                                npcId = w.id,
                                npcName = w.name,
                                kind = ImmediateReactionKind.INTERVENE,
                                summary = "${w.name} moves in to arrest you!"
                            )
                        )
                    } else if (inSettlement) {
                        reactions.add(
                            ImmediateReaction(
                                npcId = w.id,
                                npcName = w.name,
                                kind = ImmediateReactionKind.CALL_GUARDS,
                                summary = "${w.name} points you out and calls for the guards!"
                            )
                        )
                    }
                }
            }
            ConsequenceEventType.THREAT_OR_INTIMIDATION -> {
                if (targetNpc != null) {
                    if (targetNpc.id in merchantNpcIds) {
                        reactions.add(
                            ImmediateReaction(
                                npcId = targetNpc.id,
                                npcName = targetNpc.name,
                                kind = ImmediateReactionKind.REFUSE_SERVICE,
                                summary = "${targetNpc.name} bristles at your threat and refuses service."
                            )
                        )
                    } else if (isTimidRole(targetNpc)) {
                        reactions.add(
                            ImmediateReaction(
                                npcId = targetNpc.id,
                                npcName = targetNpc.name,
                                kind = ImmediateReactionKind.FLEE,
                                summary = "${targetNpc.name} backs away in fear."
                            )
                        )
                    } else {
                        reactions.add(
                            ImmediateReaction(
                                npcId = targetNpc.id,
                                npcName = targetNpc.name,
                                kind = ImmediateReactionKind.CONFRONT,
                                summary = "${targetNpc.name} squares up and warns you to back off."
                            )
                        )
                    }
                }
            }
            ConsequenceEventType.SAVE_SETTLEMENT -> {
                val cheerNpc = witnesses.firstOrNull() ?: targetNpc
                if (cheerNpc != null) {
                    reactions.add(
                        ImmediateReaction(
                            npcId = cheerNpc.id,
                            npcName = cheerNpc.name,
                            kind = ImmediateReactionKind.CHEER_OR_AID,
                            summary = "${cheerNpc.name} and the locals rally behind you in gratitude."
                        )
                    )
                }
            }
            else -> Unit
        }
        return reactions.distinctBy { it.npcId to it.kind }
    }

    // ── Decay eligibility ────────────────────────────────────────────────────

    fun decayThresholdDays(event: StoryEventEntity): Int? {
        if (event.permanent || event.decayed || !event.applied) return null
        return when {
            event.magnitude <= 1 -> DECAY_DAYS_MAG_1
            event.magnitude == 2 -> DECAY_DAYS_MAG_2
            else -> null // magnitude >= 3 is permanent
        }
    }

    fun isEligibleForDecay(event: StoryEventEntity, currentDay: Int): Boolean {
        val threshold = decayThresholdDays(event) ?: return false
        return (currentDay - event.day) >= threshold
    }

    // ── Knowledge-scoped NPC memory filter ───────────────────────────────────

    fun parseWitnessIds(witnessIdsJson: String): Set<String> {
        if (witnessIdsJson.isBlank() || witnessIdsJson == "[]") return emptySet()
        val arr = runCatching { JSONArray(witnessIdsJson) }.getOrNull() ?: return emptySet()
        return buildSet {
            for (i in 0 until arr.length()) {
                val id = arr.optString(i).trim()
                if (id.isNotBlank()) add(id)
            }
        }
    }

    /**
     * Filters committed story events strictly to those an NPC has a legitimate reason to know:
     * 1. They were the target (`event.targetId == npcId`), OR
     * 2. They witnessed it (`npcId` in `event.witnessIdsJson`), OR
     * 3. It was a public settlement/world milestone (`SAVE_SETTLEMENT`, `HARM_SETTLEMENT`, `RIVAL_PROMOTED`)
     *    in their settlement/location, OR
     * 4. They learned of it via gossip (`event.id in gossipedEventIds`).
     */
    fun filterEventsKnownToNpc(
        events: List<StoryEventEntity>,
        npcId: String,
        npcLocationId: String,
        settlementLocationIds: Set<String> = emptySet(),
        gossipedEventIds: Set<String> = emptySet()
    ): List<StoryEventEntity> {
        return events.filter { ev ->
            if (!ev.applied || ev.decayed || ev.payload.isBlank()) return@filter false
            if (ev.type in NON_CONSEQUENCE_EVENT_TYPES) return@filter false
            if (ev.targetId == npcId) return@filter true
            if (npcId in parseWitnessIds(ev.witnessIdsJson)) return@filter true
            if (ev.id in gossipedEventIds) return@filter true
            if (ev.type in PUBLIC_SETTLEMENT_EVENT_TYPES) {
                if (ev.locationId.isBlank() || ev.locationId == npcLocationId || ev.locationId in settlementLocationIds) {
                    return@filter true
                }
            }
            false
        }
    }

    /**
     * Filters committed story events for DM STATE block (removes TIME_ADVANCE, TIME_INTERRUPTED,
     * OOC, unapplied, and decayed rows).
     */
    fun filterEventsForDmState(events: List<StoryEventEntity>, limit: Int = 5): List<StoryEventEntity> {
        return events
            .filter { ev ->
                ev.applied &&
                    !ev.decayed &&
                    ev.payload.isNotBlank() &&
                    ev.type !in NON_CONSEQUENCE_EVENT_TYPES
            }
            .takeLast(limit)
    }
}

object FactionStandingPolicy {
    fun tierFor(standing: Int): ConsequenceEngine.FactionStandingTier =
        ConsequenceEngine.FactionStandingTier.fromStanding(standing)

    fun buyMultiplierFor(standing: Int): Double = tierFor(standing).buyMultiplier

    fun isEntryBlocked(standing: Int): Boolean = standing <= ConsequenceEngine.FACTION_HOSTILE_THRESHOLD

    fun isServiceRefused(standing: Int): Boolean = standing <= ConsequenceEngine.FACTION_REFUSE_SERVICE_THRESHOLD

    fun grantsAlliedShelterAndAid(standing: Int): Boolean = standing >= ConsequenceEngine.FACTION_ALLIED_THRESHOLD
}
