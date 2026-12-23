package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject

// =========================================================================
// Step 2b (Stage 2): Data-Driven EpisodeSkeleton Types, JSON Codecs &
// Pure Reference Checker (no runner / gameplay coupling).
// =========================================================================

enum class EpisodeIsolationMode {
    OPEN_WORLD,
    CLOSED_CIRCLE;

    companion object {
        fun parse(raw: String?): EpisodeIsolationMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: OPEN_WORLD
    }
}

enum class SignificanceTier {
    BACKGROUND,
    CONNECTED,
    ANCHOR;

    companion object {
        fun parse(raw: String?): SignificanceTier =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: BACKGROUND
    }
}

/**
 * Classifies where a [TextField] is used so the Stage 4 leak validator can scope
 * its checks strictly to [SPOKEN] NPC dialogue & seeded beliefs.
 */
enum class TextFieldKind {
    SPOKEN,
    DESCRIPTIVE,
    OBJECTIVE,
    EPILOGUE;

    companion object {
        fun parse(raw: String?): TextFieldKind =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: DESCRIPTIVE
    }
}

/**
 * Bounded text slot filled by Gemma (or [defaultFallback] if empty/rejected).
 * Kotlin owns length limits and leak enforcement.
 */
data class TextField(
    val id: String,
    val maxLength: Int = 160,
    val kind: TextFieldKind = TextFieldKind.DESCRIPTIVE,
    val roleHint: String = "",
    val defaultFallback: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("maxLength", maxLength)
        put("kind", kind.name)
        if (roleHint.isNotBlank()) put("roleHint", roleHint)
        if (defaultFallback.isNotBlank()) put("defaultFallback", defaultFallback)
    }

    companion object {
        fun fromJson(o: JSONObject?): TextField? {
            if (o == null) return null
            val id = o.optString("id").trim()
            if (id.isBlank()) return null
            return TextField(
                id = id,
                maxLength = o.optInt("maxLength", 160).coerceAtLeast(1),
                kind = TextFieldKind.parse(o.optString("kind")),
                roleHint = o.optString("roleHint"),
                defaultFallback = o.optString("defaultFallback")
            )
        }
    }
}

data class CastSlot(
    val slotId: String,
    val roleTag: String,
    val significance: SignificanceTier = SignificanceTier.BACKGROUND,
    val startLocationSlot: String,
    val factionSlot: String = "",
    val initialAttitude: Int = 0,
    val initialState: String = "ALIVE",
    val canBeCombatant: Boolean = false,
    val enemyTemplate: String = "",
    val hiddenAttributes: Set<String> = emptySet(),
    val publicBioField: TextField
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("slotId", slotId)
        put("roleTag", roleTag)
        put("significance", significance.name)
        put("startLocationSlot", startLocationSlot)
        if (factionSlot.isNotBlank()) put("factionSlot", factionSlot)
        if (initialAttitude != 0) put("initialAttitude", initialAttitude)
        if (initialState != "ALIVE") put("initialState", initialState)
        if (canBeCombatant) put("canBeCombatant", true)
        if (enemyTemplate.isNotBlank()) put("enemyTemplate", enemyTemplate)
        if (hiddenAttributes.isNotEmpty()) put("hiddenAttributes", JSONArray(hiddenAttributes.sorted()))
        put("publicBioField", publicBioField.toJson())
    }

    companion object {
        fun fromJson(o: JSONObject?): CastSlot? {
            if (o == null) return null
            val slotId = o.optString("slotId").trim()
            if (slotId.isBlank()) return null
            val hidden = LinkedHashSet<String>()
            o.optJSONArray("hiddenAttributes")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotBlank()) hidden.add(v)
                }
            }
            val bio = TextField.fromJson(o.optJSONObject("publicBioField"))
                ?: TextField("bio_$slotId", 120, TextFieldKind.DESCRIPTIVE)
            return CastSlot(
                slotId = slotId,
                roleTag = o.optString("roleTag", "patron"),
                significance = SignificanceTier.parse(o.optString("significance")),
                startLocationSlot = o.optString("startLocationSlot").trim(),
                factionSlot = o.optString("factionSlot").trim(),
                initialAttitude = o.optInt("initialAttitude", 0),
                initialState = o.optString("initialState", "ALIVE").ifBlank { "ALIVE" },
                canBeCombatant = o.optBoolean("canBeCombatant", false),
                enemyTemplate = o.optString("enemyTemplate").trim(),
                hiddenAttributes = hidden,
                publicBioField = bio
            )
        }
    }
}

data class LocationSlot(
    val slotId: String,
    val layoutTag: String,
    val significance: SignificanceTier = SignificanceTier.BACKGROUND,
    val connectedTo: List<String> = emptyList(),
    val initiallyLocked: Boolean = false,
    val dangerLevel: Int = 0,
    val descriptionField: TextField
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("slotId", slotId)
        put("layoutTag", layoutTag)
        put("significance", significance.name)
        if (connectedTo.isNotEmpty()) put("connectedTo", JSONArray(connectedTo))
        if (initiallyLocked) put("initiallyLocked", true)
        if (dangerLevel != 0) put("dangerLevel", dangerLevel)
        put("descriptionField", descriptionField.toJson())
    }

    companion object {
        fun fromJson(o: JSONObject?): LocationSlot? {
            if (o == null) return null
            val slotId = o.optString("slotId").trim()
            if (slotId.isBlank()) return null
            val connected = mutableListOf<String>()
            o.optJSONArray("connectedTo")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotBlank()) connected.add(v)
                }
            }
            val desc = TextField.fromJson(o.optJSONObject("descriptionField"))
                ?: TextField("loc_$slotId", 160, TextFieldKind.DESCRIPTIVE)
            return LocationSlot(
                slotId = slotId,
                layoutTag = o.optString("layoutTag", "room"),
                significance = SignificanceTier.parse(o.optString("significance")),
                connectedTo = connected,
                initiallyLocked = o.optBoolean("initiallyLocked", false),
                dangerLevel = o.optInt("dangerLevel", 0).coerceIn(0, 3),
                descriptionField = desc
            )
        }
    }
}

data class ItemSlot(
    val slotId: String,
    val locationSlot: String = "",
    val holderCastSlot: String = "",
    val significance: SignificanceTier = SignificanceTier.BACKGROUND,
    val isClueItem: Boolean = false,
    val descriptionField: TextField
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("slotId", slotId)
        if (locationSlot.isNotBlank()) put("locationSlot", locationSlot)
        if (holderCastSlot.isNotBlank()) put("holderCastSlot", holderCastSlot)
        put("significance", significance.name)
        if (isClueItem) put("isClueItem", true)
        put("descriptionField", descriptionField.toJson())
    }

    companion object {
        fun fromJson(o: JSONObject?): ItemSlot? {
            if (o == null) return null
            val slotId = o.optString("slotId").trim()
            if (slotId.isBlank()) return null
            val desc = TextField.fromJson(o.optJSONObject("descriptionField"))
                ?: TextField("item_$slotId", 80, TextFieldKind.DESCRIPTIVE)
            return ItemSlot(
                slotId = slotId,
                locationSlot = o.optString("locationSlot").trim(),
                holderCastSlot = o.optString("holderCastSlot").trim(),
                significance = SignificanceTier.parse(o.optString("significance")),
                isClueItem = o.optBoolean("isClueItem", false),
                descriptionField = desc
            )
        }
    }
}

data class FactionSlot(
    val slotId: String,
    val significance: SignificanceTier = SignificanceTier.CONNECTED,
    val archetypeTag: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("slotId", slotId)
        put("significance", significance.name)
        if (archetypeTag.isNotBlank()) put("archetypeTag", archetypeTag)
    }

    companion object {
        fun fromJson(o: JSONObject?): FactionSlot? {
            if (o == null) return null
            val slotId = o.optString("slotId").trim()
            if (slotId.isBlank()) return null
            return FactionSlot(
                slotId = slotId,
                significance = SignificanceTier.parse(o.optString("significance")),
                archetypeTag = o.optString("archetypeTag").trim()
            )
        }
    }
}

enum class GateKind {
    FREE,
    TRUST,
    CLUE,
    ROLL,
    ITEM;

    companion object {
        fun parse(raw: String?): GateKind =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: FREE
    }
}

data class GateTemplate(
    val kind: GateKind = GateKind.FREE,
    val minAttitude: Int = 0,
    val requiredClueId: String = "",
    val skill: String = "",
    val dc: Int = 12,
    val requiredItemSlot: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("kind", kind.name)
        if (minAttitude != 0) put("minAttitude", minAttitude)
        if (requiredClueId.isNotBlank()) put("requiredClueId", requiredClueId)
        if (skill.isNotBlank()) put("skill", skill)
        if (dc != 12) put("dc", dc)
        if (requiredItemSlot.isNotBlank()) put("requiredItemSlot", requiredItemSlot)
    }

    companion object {
        fun fromJson(o: JSONObject?): GateTemplate {
            if (o == null) return GateTemplate()
            return GateTemplate(
                kind = GateKind.parse(o.optString("kind")),
                minAttitude = o.optInt("minAttitude", 0),
                requiredClueId = o.optString("requiredClueId").trim(),
                skill = o.optString("skill").trim(),
                dc = o.optInt("dc", 12),
                requiredItemSlot = o.optString("requiredItemSlot").trim()
            )
        }
    }
}

data class KnowledgeFact(
    val factId: String,
    val holderSlot: String,
    val gate: GateTemplate = GateTemplate(),
    val topicKeywords: List<String> = emptyList(),
    val revealsClueId: String = "",
    val textField: TextField
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("factId", factId)
        put("holderSlot", holderSlot)
        put("gate", gate.toJson())
        if (topicKeywords.isNotEmpty()) put("topicKeywords", JSONArray(topicKeywords))
        if (revealsClueId.isNotBlank()) put("revealsClueId", revealsClueId)
        put("textField", textField.toJson())
    }

    companion object {
        fun fromJson(o: JSONObject?): KnowledgeFact? {
            if (o == null) return null
            val factId = o.optString("factId").trim()
            if (factId.isBlank()) return null
            val keywords = mutableListOf<String>()
            o.optJSONArray("topicKeywords")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotBlank()) keywords.add(v)
                }
            }
            val tf = TextField.fromJson(o.optJSONObject("textField"))
                ?: TextField("txt_$factId", 160, TextFieldKind.SPOKEN)
            return KnowledgeFact(
                factId = factId,
                holderSlot = o.optString("holderSlot").trim(),
                gate = GateTemplate.fromJson(o.optJSONObject("gate")),
                topicKeywords = keywords,
                revealsClueId = o.optString("revealsClueId").trim(),
                textField = tf
            )
        }
    }
}

enum class EpisodeTriggerKind {
    ON_PLAYER_ACTION,
    ON_TIME_ADVANCE,
    ON_CLUE_FOUND,
    ON_ROLL_RESOLVED,
    ON_LOCATION_ENTERED,
    ON_NPC_STATE_CHANGED,
    ON_COMBAT_ENDED;

    companion object {
        fun parse(raw: String?): EpisodeTriggerKind =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: ON_PLAYER_ACTION
    }
}

data class Rule(
    val ruleId: String,
    val trigger: EpisodeTriggerKind,
    val triggerFilter: String = "",
    val targetSlot: String = "",
    val actionKeywords: List<String> = emptyList(),
    val rollSkill: String = "",
    val rollDc: Int = 0,
    val conditions: ConditionExpr = ConditionExpr.AllOf(emptyList()),
    val effects: List<WorldEffectSpec> = emptyList(),
    val priority: Int = 100,
    val once: Boolean = true,
    val narrationFieldId: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("ruleId", ruleId)
        put("trigger", trigger.name)
        if (triggerFilter.isNotBlank()) put("triggerFilter", triggerFilter)
        if (targetSlot.isNotBlank()) put("targetSlot", targetSlot)
        if (actionKeywords.isNotEmpty()) put("actionKeywords", JSONArray(actionKeywords))
        if (rollSkill.isNotBlank()) put("rollSkill", rollSkill)
        if (rollDc > 0) put("rollDc", rollDc)
        put("conditions", conditions.toJson())
        put("effects", JSONArray(effects.map { it.toJson() }))
        if (priority != 100) put("priority", priority)
        put("once", once)
        if (narrationFieldId.isNotBlank()) put("narrationFieldId", narrationFieldId)
    }

    companion object {
        fun fromJson(o: JSONObject?): Rule? {
            if (o == null) return null
            val ruleId = o.optString("ruleId").trim()
            if (ruleId.isBlank()) return null
            val keywords = mutableListOf<String>()
            o.optJSONArray("actionKeywords")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotBlank()) keywords.add(v)
                }
            }
            val effects = mutableListOf<WorldEffectSpec>()
            o.optJSONArray("effects")?.let { arr ->
                for (i in 0 until arr.length()) {
                    WorldEffectSpec.fromJson(arr.optJSONObject(i))?.let { effects.add(it) }
                }
            }
            return Rule(
                ruleId = ruleId,
                trigger = EpisodeTriggerKind.parse(o.optString("trigger")),
                triggerFilter = o.optString("triggerFilter").trim(),
                targetSlot = o.optString("targetSlot").trim(),
                actionKeywords = keywords,
                rollSkill = o.optString("rollSkill").trim(),
                rollDc = o.optInt("rollDc", 0),
                conditions = ConditionExpr.fromJson(o.optJSONObject("conditions")),
                effects = effects,
                priority = o.optInt("priority", 100),
                once = o.optBoolean("once", true),
                narrationFieldId = o.optString("narrationFieldId").trim()
            )
        }
    }
}

enum class OutcomeTier {
    SUCCESS,
    PARTIAL,
    FAIL,
    UNCHECKED;

    companion object {
        fun parse(raw: String?): OutcomeTier =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: UNCHECKED
    }
}

data class WorldDelta(
    val effect: WorldEffectSpec,
    val summaryFieldId: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("effect", effect.toJson())
        if (summaryFieldId.isNotBlank()) put("summaryFieldId", summaryFieldId)
    }

    companion object {
        fun fromJson(o: JSONObject?): WorldDelta? {
            if (o == null) return null
            val eff = WorldEffectSpec.fromJson(o.optJSONObject("effect")) ?: return null
            return WorldDelta(
                effect = eff,
                summaryFieldId = o.optString("summaryFieldId").trim()
            )
        }
    }
}

data class OutcomeBlock(
    val tier: OutcomeTier,
    val deltas: List<WorldDelta> = emptyList(),
    val gainingFactionSlots: List<String> = emptyList(),
    val losingFactionSlots: List<String> = emptyList(),
    val epilogueField: TextField
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("tier", tier.name)
        put("deltas", JSONArray(deltas.map { it.toJson() }))
        if (gainingFactionSlots.isNotEmpty()) put("gainingFactionSlots", JSONArray(gainingFactionSlots))
        if (losingFactionSlots.isNotEmpty()) put("losingFactionSlots", JSONArray(losingFactionSlots))
        put("epilogueField", epilogueField.toJson())
    }

    companion object {
        fun fromJson(o: JSONObject?): OutcomeBlock? {
            if (o == null) return null
            val tier = OutcomeTier.parse(o.optString("tier"))
            val deltas = mutableListOf<WorldDelta>()
            o.optJSONArray("deltas")?.let { arr ->
                for (i in 0 until arr.length()) {
                    WorldDelta.fromJson(arr.optJSONObject(i))?.let { deltas.add(it) }
                }
            }
            val gaining = mutableListOf<String>()
            o.optJSONArray("gainingFactionSlots")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotBlank()) gaining.add(v)
                }
            }
            val losing = mutableListOf<String>()
            o.optJSONArray("losingFactionSlots")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotBlank()) losing.add(v)
                }
            }
            val epilogue = TextField.fromJson(o.optJSONObject("epilogueField"))
                ?: TextField("epi_${tier.name.lowercase()}", 180, TextFieldKind.EPILOGUE)
            return OutcomeBlock(
                tier = tier,
                deltas = deltas,
                gainingFactionSlots = gaining,
                losingFactionSlots = losing,
                epilogueField = epilogue
            )
        }
    }
}

data class StageObjectiveSpec(
    val stageId: String,
    val objectiveField: TextField
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("stageId", stageId)
        put("objectiveField", objectiveField.toJson())
    }

    companion object {
        fun fromJson(o: JSONObject?): StageObjectiveSpec? {
            if (o == null) return null
            val stageId = o.optString("stageId").trim()
            if (stageId.isBlank()) return null
            val field = TextField.fromJson(o.optJSONObject("objectiveField"))
                ?: TextField("obj_$stageId", 120, TextFieldKind.OBJECTIVE)
            return StageObjectiveSpec(stageId = stageId, objectiveField = field)
        }
    }
}

data class ScheduledEventTemplate(
    val id: String,
    val offsetMinutes: Int,
    val title: String,
    val description: String = "",
    val effects: List<WorldEffectSpec> = emptyList(),
    val interrupts: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("offsetMinutes", offsetMinutes)
        put("title", title)
        if (description.isNotBlank()) put("description", description)
        put("effects", JSONArray(effects.map { it.toJson() }))
        put("interrupts", interrupts)
    }

    companion object {
        fun fromJson(o: JSONObject?): ScheduledEventTemplate? {
            if (o == null) return null
            val id = o.optString("id").trim()
            if (id.isBlank()) return null
            val effs = mutableListOf<WorldEffectSpec>()
            o.optJSONArray("effects")?.let { arr ->
                for (i in 0 until arr.length()) {
                    WorldEffectSpec.fromJson(arr.optJSONObject(i))?.let { effs.add(it) }
                }
            }
            return ScheduledEventTemplate(
                id = id,
                offsetMinutes = o.optInt("offsetMinutes", 0).coerceAtLeast(0),
                title = o.optString("title"),
                description = o.optString("description"),
                effects = effs,
                interrupts = o.optBoolean("interrupts", true)
            )
        }
    }
}

data class ClueSlotSpec(
    val clueId: String,
    val locationSlot: String = "",
    val viaKnowledgeFactId: String = "",
    val skill: String = "",
    val dc: Int = 11,
    val plainSight: Boolean = false,
    val textField: TextField
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("clueId", clueId)
        if (locationSlot.isNotBlank()) put("locationSlot", locationSlot)
        if (viaKnowledgeFactId.isNotBlank()) put("viaKnowledgeFactId", viaKnowledgeFactId)
        if (skill.isNotBlank()) put("skill", skill)
        if (dc != 11) put("dc", dc)
        if (plainSight) put("plainSight", true)
        put("textField", textField.toJson())
    }

    companion object {
        fun fromJson(o: JSONObject?): ClueSlotSpec? {
            if (o == null) return null
            val clueId = o.optString("clueId").trim()
            if (clueId.isBlank()) return null
            val tf = TextField.fromJson(o.optJSONObject("textField"))
                ?: TextField("txt_$clueId", 140, TextFieldKind.DESCRIPTIVE)
            return ClueSlotSpec(
                clueId = clueId,
                locationSlot = o.optString("locationSlot").trim(),
                viaKnowledgeFactId = o.optString("viaKnowledgeFactId").trim(),
                skill = o.optString("skill").trim(),
                dc = o.optInt("dc", 11),
                plainSight = o.optBoolean("plainSight", false),
                textField = tf
            )
        }
    }
}

enum class CounterThresholdOp {
    AT_LEAST,
    AT_MOST;

    companion object {
        fun parse(raw: String?): CounterThresholdOp =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: AT_LEAST
    }
}

data class CounterThresholdSpec(
    val thresholdId: String,
    val counterKey: String,
    val op: CounterThresholdOp = CounterThresholdOp.AT_LEAST,
    val value: Int = 0,
    val effects: List<WorldEffectSpec> = emptyList(),
    val once: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("thresholdId", thresholdId)
        put("counterKey", counterKey)
        put("op", op.name)
        put("value", value)
        put("effects", JSONArray(effects.map { it.toJson() }))
        put("once", once)
    }

    companion object {
        fun fromJson(o: JSONObject?): CounterThresholdSpec? {
            if (o == null) return null
            val id = o.optString("thresholdId").trim()
            val key = o.optString("counterKey").trim()
            if (id.isBlank() || key.isBlank()) return null
            val effs = mutableListOf<WorldEffectSpec>()
            o.optJSONArray("effects")?.let { arr ->
                for (i in 0 until arr.length()) {
                    WorldEffectSpec.fromJson(arr.optJSONObject(i))?.let { effs.add(it) }
                }
            }
            return CounterThresholdSpec(
                thresholdId = id,
                counterKey = key,
                op = CounterThresholdOp.parse(o.optString("op")),
                value = o.optInt("value", 0),
                effects = effs,
                once = o.optBoolean("once", true)
            )
        }
    }
}

sealed class MechanicModuleSpec {
    data class ClockPhase(
        val startMinuteOfDay: Int? = null,
        val deadlineOffsetMinutes: Int = 180,
        val phaseCount: Int = 3,
        val deadlineOutcome: OutcomeTier = OutcomeTier.UNCHECKED,
        val scheduledEvents: List<ScheduledEventTemplate> = emptyList()
    ) : MechanicModuleSpec()

    data class ClueVerdict(
        val clues: List<ClueSlotSpec>,
        val minCluesForSuccess: Int = 3,
        val minCluesForPartial: Int = 2,
        val targetSlotId: String,
        val authoritySlotId: String = "",
        val allowWrongAccusationRetry: Boolean = false
    ) : MechanicModuleSpec()

    data class Counter(
        val counters: List<WorldCounterState>,
        val thresholds: List<CounterThresholdSpec> = emptyList()
    ) : MechanicModuleSpec()

    data class SiteClear(
        val siteLocationSlot: String,
        val targetClears: Int = 1,
        val enemyRole: String = "Hostile",
        val enemyCount: Int = 2,
        val successOutcome: OutcomeTier = OutcomeTier.SUCCESS,
        val defeatOutcome: OutcomeTier = OutcomeTier.FAIL,
        val fleeOutcome: OutcomeTier? = OutcomeTier.PARTIAL
    ) : MechanicModuleSpec()

    data class WaveDefense(
        val defenseLocationSlot: String,
        val totalWaves: Int = 3,
        val waveIntervalMinutes: Int = 60,
        val enemyRole: String = "Raider",
        val baseEnemyCount: Int = 2,
        val maxBreaches: Int = 2,
        val holdOutcome: OutcomeTier = OutcomeTier.SUCCESS,
        val breachOutcome: OutcomeTier = OutcomeTier.FAIL
    ) : MechanicModuleSpec()

    fun toJson(): JSONObject = when (this) {
        is ClockPhase -> JSONObject().apply {
            put("moduleType", "CLOCK_PHASE")
            if (startMinuteOfDay != null) put("startMinuteOfDay", startMinuteOfDay)
            put("deadlineOffsetMinutes", deadlineOffsetMinutes)
            put("phaseCount", phaseCount)
            put("deadlineOutcome", deadlineOutcome.name)
            put("scheduledEvents", JSONArray(scheduledEvents.map { it.toJson() }))
        }
        is ClueVerdict -> JSONObject().apply {
            put("moduleType", "CLUE_VERDICT")
            put("clues", JSONArray(clues.map { it.toJson() }))
            put("minCluesForSuccess", minCluesForSuccess)
            put("minCluesForPartial", minCluesForPartial)
            put("targetSlotId", targetSlotId)
            if (authoritySlotId.isNotBlank()) put("authoritySlotId", authoritySlotId)
            if (allowWrongAccusationRetry) put("allowWrongAccusationRetry", true)
        }
        is Counter -> JSONObject().apply {
            put("moduleType", "COUNTER")
            put("counters", JSONArray(counters.map { it.toJson() }))
            put("thresholds", JSONArray(thresholds.map { it.toJson() }))
        }
        is SiteClear -> JSONObject().apply {
            put("moduleType", "SITE_CLEAR")
            put("siteLocationSlot", siteLocationSlot)
            put("targetClears", targetClears)
            put("enemyRole", enemyRole)
            put("enemyCount", enemyCount)
            put("successOutcome", successOutcome.name)
            put("defeatOutcome", defeatOutcome.name)
            if (fleeOutcome != null) put("fleeOutcome", fleeOutcome.name)
        }
        is WaveDefense -> JSONObject().apply {
            put("moduleType", "WAVE_DEFENSE")
            put("defenseLocationSlot", defenseLocationSlot)
            put("totalWaves", totalWaves)
            put("waveIntervalMinutes", waveIntervalMinutes)
            put("enemyRole", enemyRole)
            put("baseEnemyCount", baseEnemyCount)
            put("maxBreaches", maxBreaches)
            put("holdOutcome", holdOutcome.name)
            put("breachOutcome", breachOutcome.name)
        }
    }

    companion object {
        fun fromJson(o: JSONObject?): MechanicModuleSpec? {
            if (o == null) return null
            return when (o.optString("moduleType").trim().uppercase()) {
                "CLOCK_PHASE" -> {
                    val events = mutableListOf<ScheduledEventTemplate>()
                    o.optJSONArray("scheduledEvents")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            ScheduledEventTemplate.fromJson(arr.optJSONObject(i))?.let { events.add(it) }
                        }
                    }
                    val startMin = if (o.has("startMinuteOfDay") && !o.isNull("startMinuteOfDay")) {
                        o.optInt("startMinuteOfDay").coerceIn(0, 1439)
                    } else null
                    ClockPhase(
                        startMinuteOfDay = startMin,
                        deadlineOffsetMinutes = o.optInt("deadlineOffsetMinutes", 180).coerceAtLeast(1),
                        phaseCount = o.optInt("phaseCount", 3).coerceAtLeast(1),
                        deadlineOutcome = OutcomeTier.parse(o.optString("deadlineOutcome")),
                        scheduledEvents = events
                    )
                }
                "CLUE_VERDICT" -> {
                    val clues = mutableListOf<ClueSlotSpec>()
                    o.optJSONArray("clues")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            ClueSlotSpec.fromJson(arr.optJSONObject(i))?.let { clues.add(it) }
                        }
                    }
                    val target = o.optString("targetSlotId").trim()
                    if (target.isBlank()) return null
                    ClueVerdict(
                        clues = clues,
                        minCluesForSuccess = o.optInt("minCluesForSuccess", 3).coerceAtLeast(1),
                        minCluesForPartial = o.optInt("minCluesForPartial", 2).coerceAtLeast(0),
                        targetSlotId = target,
                        authoritySlotId = o.optString("authoritySlotId").trim(),
                        allowWrongAccusationRetry = o.optBoolean("allowWrongAccusationRetry", false)
                    )
                }
                "COUNTER" -> {
                    val counters = mutableListOf<WorldCounterState>()
                    o.optJSONArray("counters")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            WorldCounterState.fromJson(arr.optJSONObject(i))?.let { counters.add(it) }
                        }
                    }
                    val thresholds = mutableListOf<CounterThresholdSpec>()
                    o.optJSONArray("thresholds")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            CounterThresholdSpec.fromJson(arr.optJSONObject(i))?.let { thresholds.add(it) }
                        }
                    }
                    Counter(counters = counters, thresholds = thresholds)
                }
                "SITE_CLEAR" -> {
                    val siteSlot = o.optString("siteLocationSlot").trim()
                    if (siteSlot.isBlank()) return null
                    val fleeRaw = o.optString("fleeOutcome").trim()
                    SiteClear(
                        siteLocationSlot = siteSlot,
                        targetClears = o.optInt("targetClears", 1).coerceAtLeast(1),
                        enemyRole = o.optString("enemyRole", "Hostile").ifBlank { "Hostile" },
                        enemyCount = o.optInt("enemyCount", 2).coerceAtLeast(1),
                        successOutcome = OutcomeTier.parse(o.optString("successOutcome", OutcomeTier.SUCCESS.name)),
                        defeatOutcome = OutcomeTier.parse(o.optString("defeatOutcome", OutcomeTier.FAIL.name)),
                        fleeOutcome = if (fleeRaw.isBlank()) null else OutcomeTier.parse(fleeRaw)
                    )
                }
                "WAVE_DEFENSE" -> {
                    val defSlot = o.optString("defenseLocationSlot").trim()
                    if (defSlot.isBlank()) return null
                    WaveDefense(
                        defenseLocationSlot = defSlot,
                        totalWaves = o.optInt("totalWaves", 3).coerceAtLeast(1),
                        waveIntervalMinutes = o.optInt("waveIntervalMinutes", 60).coerceAtLeast(5),
                        enemyRole = o.optString("enemyRole", "Raider").ifBlank { "Raider" },
                        baseEnemyCount = o.optInt("baseEnemyCount", 2).coerceAtLeast(1),
                        maxBreaches = o.optInt("maxBreaches", 2).coerceAtLeast(1),
                        holdOutcome = OutcomeTier.parse(o.optString("holdOutcome", OutcomeTier.SUCCESS.name)),
                        breachOutcome = OutcomeTier.parse(o.optString("breachOutcome", OutcomeTier.FAIL.name))
                    )
                }
                else -> null // Unknown module type tolerated cleanly
            }
        }
    }
}

data class EpisodeSkeleton(
    val skeletonId: String,
    val titleField: TextField,
    val hookField: TextField,
    val initialStage: String = "START",
    val isolationMode: EpisodeIsolationMode = EpisodeIsolationMode.OPEN_WORLD,
    val stageObjectives: List<StageObjectiveSpec> = emptyList(),
    val restPolicy: RestPolicy = RestPolicy(),
    val castSlots: List<CastSlot> = emptyList(),
    val locationSlots: List<LocationSlot> = emptyList(),
    val itemSlots: List<ItemSlot> = emptyList(),
    val factionSlots: List<FactionSlot> = emptyList(),
    val knowledgeFacts: List<KnowledgeFact> = emptyList(),
    val modules: List<MechanicModuleSpec> = emptyList(),
    val rules: List<Rule> = emptyList(),
    val outcomes: Map<OutcomeTier, OutcomeBlock> = emptyMap(),
    val extraTextFields: List<TextField> = emptyList()
) {
    fun allTextFields(): List<TextField> {
        val out = mutableListOf<TextField>()
        out.add(titleField)
        out.add(hookField)
        stageObjectives.forEach { out.add(it.objectiveField) }
        castSlots.forEach { out.add(it.publicBioField) }
        locationSlots.forEach { out.add(it.descriptionField) }
        itemSlots.forEach { out.add(it.descriptionField) }
        knowledgeFacts.forEach { out.add(it.textField) }
        modules.filterIsInstance<MechanicModuleSpec.ClueVerdict>().forEach { cv ->
            cv.clues.forEach { out.add(it.textField) }
        }
        outcomes.values.forEach { out.add(it.epilogueField) }
        out.addAll(extraTextFields)
        return out
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("skeletonId", skeletonId)
        put("titleField", titleField.toJson())
        put("hookField", hookField.toJson())
        put("initialStage", initialStage)
        put("isolationMode", isolationMode.name)
        put("stageObjectives", JSONArray(stageObjectives.map { it.toJson() }))
        put("restPolicy", restPolicy.toJson())
        put("castSlots", JSONArray(castSlots.map { it.toJson() }))
        put("locationSlots", JSONArray(locationSlots.map { it.toJson() }))
        put("itemSlots", JSONArray(itemSlots.map { it.toJson() }))
        put("factionSlots", JSONArray(factionSlots.map { it.toJson() }))
        put("knowledgeFacts", JSONArray(knowledgeFacts.map { it.toJson() }))
        put("modules", JSONArray(modules.map { it.toJson() }))
        put("rules", JSONArray(rules.map { it.toJson() }))
        val outcomesObj = JSONObject()
        outcomes.forEach { (tier, block) -> outcomesObj.put(tier.name, block.toJson()) }
        put("outcomes", outcomesObj)
        if (extraTextFields.isNotEmpty()) put("extraTextFields", JSONArray(extraTextFields.map { it.toJson() }))
    }

    companion object {
        fun fromJson(o: JSONObject?): EpisodeSkeleton? {
            if (o == null) return null
            val id = o.optString("skeletonId").trim()
            if (id.isBlank()) return null
            val title = TextField.fromJson(o.optJSONObject("titleField"))
                ?: TextField("ep_title", 48, TextFieldKind.DESCRIPTIVE)
            val hook = TextField.fromJson(o.optJSONObject("hookField"))
                ?: TextField("ep_hook", 220, TextFieldKind.DESCRIPTIVE)
            val stageObjs = mutableListOf<StageObjectiveSpec>()
            o.optJSONArray("stageObjectives")?.let { arr ->
                for (i in 0 until arr.length()) StageObjectiveSpec.fromJson(arr.optJSONObject(i))?.let { stageObjs.add(it) }
            }
            val cast = mutableListOf<CastSlot>()
            o.optJSONArray("castSlots")?.let { arr ->
                for (i in 0 until arr.length()) CastSlot.fromJson(arr.optJSONObject(i))?.let { cast.add(it) }
            }
            val locs = mutableListOf<LocationSlot>()
            o.optJSONArray("locationSlots")?.let { arr ->
                for (i in 0 until arr.length()) LocationSlot.fromJson(arr.optJSONObject(i))?.let { locs.add(it) }
            }
            val items = mutableListOf<ItemSlot>()
            o.optJSONArray("itemSlots")?.let { arr ->
                for (i in 0 until arr.length()) ItemSlot.fromJson(arr.optJSONObject(i))?.let { items.add(it) }
            }
            val factions = mutableListOf<FactionSlot>()
            o.optJSONArray("factionSlots")?.let { arr ->
                for (i in 0 until arr.length()) FactionSlot.fromJson(arr.optJSONObject(i))?.let { factions.add(it) }
            }
            val facts = mutableListOf<KnowledgeFact>()
            o.optJSONArray("knowledgeFacts")?.let { arr ->
                for (i in 0 until arr.length()) KnowledgeFact.fromJson(arr.optJSONObject(i))?.let { facts.add(it) }
            }
            val mods = mutableListOf<MechanicModuleSpec>()
            o.optJSONArray("modules")?.let { arr ->
                for (i in 0 until arr.length()) MechanicModuleSpec.fromJson(arr.optJSONObject(i))?.let { mods.add(it) }
            }
            val rules = mutableListOf<Rule>()
            o.optJSONArray("rules")?.let { arr ->
                for (i in 0 until arr.length()) Rule.fromJson(arr.optJSONObject(i))?.let { rules.add(it) }
            }
            val outcomes = LinkedHashMap<OutcomeTier, OutcomeBlock>()
            o.optJSONObject("outcomes")?.let { outObj ->
                val keys = outObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    OutcomeBlock.fromJson(outObj.optJSONObject(k))?.let { block ->
                        outcomes[block.tier] = block
                    }
                }
            }
            val extras = mutableListOf<TextField>()
            o.optJSONArray("extraTextFields")?.let { arr ->
                for (i in 0 until arr.length()) TextField.fromJson(arr.optJSONObject(i))?.let { extras.add(it) }
            }
            return EpisodeSkeleton(
                skeletonId = id,
                titleField = title,
                hookField = hook,
                initialStage = o.optString("initialStage", "START").ifBlank { "START" },
                isolationMode = EpisodeIsolationMode.parse(o.optString("isolationMode")),
                stageObjectives = stageObjs,
                restPolicy = RestPolicy.fromJson(o.optJSONObject("restPolicy")),
                castSlots = cast,
                locationSlots = locs,
                itemSlots = items,
                factionSlots = factions,
                knowledgeFacts = facts,
                modules = mods,
                rules = rules,
                outcomes = outcomes,
                extraTextFields = extras
            )
        }
    }
}

/**
 * Typed runtime state persisted inside [StoryStateEntity.flags] under `"activeEpisode"`.
 */
data class EpisodeRuntimeState(
    val episodeId: String,
    val skeletonId: String,
    val stage: String = "START",
    val isolationMode: EpisodeIsolationMode = EpisodeIsolationMode.OPEN_WORLD,
    val completed: Boolean = false,
    val resolvedOutcome: OutcomeTier? = null,
    val questId: String = "",
    val castBindings: Map<String, String> = emptyMap(),
    val locationBindings: Map<String, String> = emptyMap(),
    val itemBindings: Map<String, String> = emptyMap(),
    val factionBindings: Map<String, String> = emptyMap(),
    val clueIds: List<String> = emptyList(),
    val filledTexts: Map<String, String> = emptyMap(),
    val stageObjectives: Map<String, String> = emptyMap(),
    val firedRuleIds: Set<String> = emptySet(),
    val episodeFlags: Map<String, String> = emptyMap(),
    val npcStates: Map<String, String> = emptyMap(),
    val pendingMessages: List<String> = emptyList(),
    val scheduledEventIds: List<String> = emptyList(),
    val compiledRules: List<Rule> = emptyList(),
    val outcomes: Map<OutcomeTier, OutcomeBlock> = emptyMap()
) {
    fun isSlotBoundNpc(npcId: String): Boolean =
        npcId.isNotBlank() && npcId in castBindings.values

    fun toJson(): JSONObject = JSONObject().apply {
        put("episodeId", episodeId)
        put("skeletonId", skeletonId)
        put("stage", stage)
        put("isolationMode", isolationMode.name)
        put("completed", completed)
        if (resolvedOutcome != null) put("resolvedOutcome", resolvedOutcome.name)
        if (questId.isNotBlank()) put("questId", questId)
        put("castBindings", JSONObject(castBindings))
        put("locationBindings", JSONObject(locationBindings))
        put("itemBindings", JSONObject(itemBindings))
        put("factionBindings", JSONObject(factionBindings))
        if (clueIds.isNotEmpty()) put("clueIds", JSONArray(clueIds))
        put("filledTexts", JSONObject(filledTexts))
        put("stageObjectives", JSONObject(stageObjectives))
        put("firedRuleIds", JSONArray(firedRuleIds.sorted()))
        put("episodeFlags", JSONObject(episodeFlags))
        put("npcStates", JSONObject(npcStates))
        if (pendingMessages.isNotEmpty()) put("pendingMessages", JSONArray(pendingMessages))
        if (scheduledEventIds.isNotEmpty()) put("scheduledEventIds", JSONArray(scheduledEventIds))
        put("compiledRules", JSONArray(compiledRules.map { it.toJson() }))
        val outObj = JSONObject()
        outcomes.forEach { (tier, block) -> outObj.put(tier.name, block.toJson()) }
        put("outcomes", outObj)
    }

    companion object {
        private fun readStringMap(o: JSONObject?): Map<String, String> {
            if (o == null) return emptyMap()
            val out = LinkedHashMap<String, String>()
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = o.optString(k)
            }
            return out
        }

        private fun readStringList(arr: JSONArray?): List<String> {
            if (arr == null) return emptyList()
            val out = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val v = arr.optString(i).trim()
                if (v.isNotBlank()) out.add(v)
            }
            return out
        }

        fun fromJson(o: JSONObject?): EpisodeRuntimeState? {
            if (o == null) return null
            val epId = o.optString("episodeId").trim()
            val skelId = o.optString("skeletonId").trim()
            if (epId.isBlank() || skelId.isBlank()) return null
            val fired = readStringList(o.optJSONArray("firedRuleIds")).toSet()
            val rules = mutableListOf<Rule>()
            o.optJSONArray("compiledRules")?.let { arr ->
                for (i in 0 until arr.length()) Rule.fromJson(arr.optJSONObject(i))?.let { rules.add(it) }
            }
            val outcomes = LinkedHashMap<OutcomeTier, OutcomeBlock>()
            o.optJSONObject("outcomes")?.let { outObj ->
                val keys = outObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    OutcomeBlock.fromJson(outObj.optJSONObject(k))?.let { block ->
                        outcomes[block.tier] = block
                    }
                }
            }
            val resolvedRaw = o.optString("resolvedOutcome").trim()
            val resolved = if (resolvedRaw.isBlank()) null else OutcomeTier.parse(resolvedRaw)
            return EpisodeRuntimeState(
                episodeId = epId,
                skeletonId = skelId,
                stage = o.optString("stage", "START").ifBlank { "START" },
                isolationMode = EpisodeIsolationMode.parse(o.optString("isolationMode")),
                completed = o.optBoolean("completed", false),
                resolvedOutcome = resolved,
                questId = o.optString("questId").trim(),
                castBindings = readStringMap(o.optJSONObject("castBindings")),
                locationBindings = readStringMap(o.optJSONObject("locationBindings")),
                itemBindings = readStringMap(o.optJSONObject("itemBindings")),
                factionBindings = readStringMap(o.optJSONObject("factionBindings")),
                clueIds = readStringList(o.optJSONArray("clueIds")),
                filledTexts = readStringMap(o.optJSONObject("filledTexts")),
                stageObjectives = readStringMap(o.optJSONObject("stageObjectives")),
                firedRuleIds = fired,
                episodeFlags = readStringMap(o.optJSONObject("episodeFlags")),
                npcStates = readStringMap(o.optJSONObject("npcStates")),
                pendingMessages = readStringList(o.optJSONArray("pendingMessages")),
                scheduledEventIds = readStringList(o.optJSONArray("scheduledEventIds")),
                compiledRules = rules,
                outcomes = outcomes
            )
        }
    }
}

/**
 * Optional open-world entity bindings passed to [EpisodeRunner.startEpisode] so real locations,
 * factions, NPCs, and lead quests in the campaign are bound directly without overwriting them.
 */
data class PreboundSlots(
    val locations: Map<String, String> = emptyMap(),
    val factions: Map<String, String> = emptyMap(),
    val cast: Map<String, String> = emptyMap(),
    val existingQuestId: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        if (locations.isNotEmpty()) put("locations", JSONObject(locations))
        if (factions.isNotEmpty()) put("factions", JSONObject(factions))
        if (cast.isNotEmpty()) put("cast", JSONObject(cast))
        if (existingQuestId.isNotBlank()) put("existingQuestId", existingQuestId)
    }

    companion object {
        val EMPTY = PreboundSlots()

        private fun readMap(o: JSONObject?): Map<String, String> {
            if (o == null) return emptyMap()
            val out = LinkedHashMap<String, String>()
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next().trim()
                val v = o.optString(k).trim()
                if (k.isNotBlank() && v.isNotBlank()) out[k] = v
            }
            return out
        }

        fun fromJson(o: JSONObject?): PreboundSlots {
            if (o == null) return EMPTY
            return PreboundSlots(
                locations = readMap(o.optJSONObject("locations")),
                factions = readMap(o.optJSONObject("factions")),
                cast = readMap(o.optJSONObject("cast")),
                existingQuestId = o.optString("existingQuestId").trim()
            )
        }
    }
}

/**
 * Pending 1-line confirmation before locking the player into a [EpisodeIsolationMode.CLOSED_CIRCLE]
 * lead. Persisted in [StoryStateEntity.flags] under `"pendingEpisodeStart"`.
 */
data class PendingEpisodeStart(
    val skeletonId: String,
    val promptText: String,
    val seasonId: String = "",
    val questId: String = "",
    val locationId: String = "",
    val prebound: PreboundSlots = PreboundSlots.EMPTY,
    val filledTexts: Map<String, String> = emptyMap()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("skeletonId", skeletonId)
        put("promptText", promptText)
        if (seasonId.isNotBlank()) put("seasonId", seasonId)
        if (questId.isNotBlank()) put("questId", questId)
        if (locationId.isNotBlank()) put("locationId", locationId)
        if (prebound != PreboundSlots.EMPTY) put("prebound", prebound.toJson())
        if (filledTexts.isNotEmpty()) put("filledTexts", JSONObject(filledTexts))
    }

    companion object {
        fun fromJson(o: JSONObject?): PendingEpisodeStart? {
            if (o == null) return null
            val skelId = o.optString("skeletonId").trim()
            if (skelId.isBlank()) return null
            val prompt = o.optString("promptText").trim()
            val texts = LinkedHashMap<String, String>()
            o.optJSONObject("filledTexts")?.let { ft ->
                val keys = ft.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    texts[k] = ft.optString(k)
                }
            }
            return PendingEpisodeStart(
                skeletonId = skelId,
                promptText = prompt,
                seasonId = o.optString("seasonId").trim(),
                questId = o.optString("questId").trim(),
                locationId = o.optString("locationId").trim(),
                prebound = PreboundSlots.fromJson(o.optJSONObject("prebound")),
                filledTexts = texts
            )
        }
    }
}

// =========================================================================
// Pure Referential Integrity Checker
// =========================================================================

/**
 * Pure validator verifying that every slot, clue, fact, counter, and text field ID
 * referenced anywhere in [skeleton] exists. Returns an empty list when clean.
 */
fun checkSkeletonReferences(skeleton: EpisodeSkeleton): List<String> {
    val problems = mutableListOf<String>()

    val castIds = skeleton.castSlots.map { it.slotId }.toSet()
    val locIds = skeleton.locationSlots.map { it.slotId }.toSet()
    val itemIds = skeleton.itemSlots.map { it.slotId }.toSet()
    val factionIds = skeleton.factionSlots.map { it.slotId }.toSet()
    val factIds = skeleton.knowledgeFacts.map { it.factId }.toSet()
    val textFieldIds = skeleton.allTextFields().map { it.id }.toSet()

    val clueIds = skeleton.modules
        .filterIsInstance<MechanicModuleSpec.ClueVerdict>()
        .flatMap { it.clues.map { c -> c.clueId } }
        .toSet()

    val counterKeys = LinkedHashSet<String>().apply {
        skeleton.modules.filterIsInstance<MechanicModuleSpec.Counter>().forEach { m ->
            m.counters.forEach { add(it.key) }
        }
        if (skeleton.modules.any { it is MechanicModuleSpec.ClockPhase }) add("phase")
        if (skeleton.modules.any { it is MechanicModuleSpec.ClueVerdict }) add("clues_found")
        if (skeleton.modules.any { it is MechanicModuleSpec.SiteClear }) add("site_clears")
        if (skeleton.modules.any { it is MechanicModuleSpec.WaveDefense }) {
            add("waves_cleared")
            add("breaches")
        }
    }

    // 1. CastSlot references
    for (c in skeleton.castSlots) {
        if (c.startLocationSlot.isBlank() || c.startLocationSlot !in locIds) {
            problems.add("CastSlot '${c.slotId}' references missing startLocationSlot '${c.startLocationSlot}'.")
        }
        if (c.factionSlot.isNotBlank() && c.factionSlot !in factionIds) {
            problems.add("CastSlot '${c.slotId}' references missing factionSlot '${c.factionSlot}'.")
        }
    }

    // 2. LocationSlot connections
    for (loc in skeleton.locationSlots) {
        for (dest in loc.connectedTo) {
            if (dest !in locIds) {
                problems.add("LocationSlot '${loc.slotId}' connects to missing locationSlot '$dest'.")
            }
        }
    }

    // 3. ItemSlot placement/holder references
    for (item in skeleton.itemSlots) {
        if (item.locationSlot.isNotBlank() && item.locationSlot !in locIds) {
            problems.add("ItemSlot '${item.slotId}' references missing locationSlot '${item.locationSlot}'.")
        }
        if (item.holderCastSlot.isNotBlank() && item.holderCastSlot !in castIds) {
            problems.add("ItemSlot '${item.slotId}' references missing holderCastSlot '${item.holderCastSlot}'.")
        }
    }

    // 4. KnowledgeFact references
    for (fact in skeleton.knowledgeFacts) {
        if (fact.holderSlot !in castIds) {
            problems.add("KnowledgeFact '${fact.factId}' references missing holderSlot '${fact.holderSlot}'.")
        }
        if (fact.gate.kind == GateKind.ITEM && fact.gate.requiredItemSlot !in itemIds) {
            problems.add("KnowledgeFact '${fact.factId}' ITEM gate references missing itemSlot '${fact.gate.requiredItemSlot}'.")
        }
        if (fact.gate.kind == GateKind.CLUE && fact.gate.requiredClueId !in clueIds) {
            problems.add("KnowledgeFact '${fact.factId}' CLUE gate references missing clueId '${fact.gate.requiredClueId}'.")
        }
        if (fact.revealsClueId.isNotBlank() && fact.revealsClueId !in clueIds) {
            problems.add("KnowledgeFact '${fact.factId}' reveals missing clueId '${fact.revealsClueId}'.")
        }
    }

    // Helper: check effects list
    fun checkEffects(ownerLabel: String, effects: List<WorldEffectSpec>) {
        for (eff in effects) {
            when (eff.kind) {
                WorldEffectKind.UNLOCK_LOCATION, WorldEffectKind.LOCK_LOCATION -> {
                    if (eff.target !in locIds) {
                        problems.add("$ownerLabel ${eff.kind} references missing locationSlot '${eff.target}'.")
                    }
                }
                WorldEffectKind.SET_NPC_STATE, WorldEffectKind.DELTA_NPC_ATTITUDE -> {
                    if (eff.target !in castIds) {
                        problems.add("$ownerLabel ${eff.kind} references missing castSlot '${eff.target}'.")
                    }
                }
                WorldEffectKind.GIVE_ITEM, WorldEffectKind.SPEND_ITEM -> {
                    if (eff.target !in itemIds) {
                        problems.add("$ownerLabel ${eff.kind} references missing itemSlot '${eff.target}'.")
                    }
                }
                WorldEffectKind.SET_COUNTER, WorldEffectKind.DELTA_COUNTER -> {
                    if (eff.target !in counterKeys) {
                        problems.add("$ownerLabel ${eff.kind} references missing counter '${eff.target}'.")
                    }
                }
                WorldEffectKind.APPLY_WORLD_MUTATION -> {
                    if (eff.target !in factionIds && eff.target !in castIds && eff.target !in locIds) {
                        problems.add("$ownerLabel APPLY_WORLD_MUTATION references unknown slot '${eff.target}'.")
                    }
                }
                WorldEffectKind.END_EPISODE -> {
                    val tier = OutcomeTier.entries.firstOrNull { it.name.equals(eff.value, ignoreCase = true) }
                    if (tier == null || tier !in skeleton.outcomes) {
                        problems.add("$ownerLabel END_EPISODE references missing outcome tier '${eff.value}'.")
                    }
                }
                else -> {}
            }
        }
    }

    // Helper: check ConditionExpr tree
    fun checkConditionExpr(ownerLabel: String, expr: ConditionExpr) {
        when (expr) {
            is ConditionExpr.AllOf -> expr.children.forEach { checkConditionExpr(ownerLabel, it) }
            is ConditionExpr.AnyOf -> expr.children.forEach { checkConditionExpr(ownerLabel, it) }
            is ConditionExpr.Leaf -> {
                val s = expr.spec
                when (s.kind) {
                    WorldConditionKind.CLUE_FOUND -> {
                        if (s.target !in clueIds) problems.add("$ownerLabel CLUE_FOUND references missing clueId '${s.target}'.")
                    }
                    WorldConditionKind.COUNTER_AT_LEAST, WorldConditionKind.COUNTER_AT_MOST -> {
                        if (s.target !in counterKeys) problems.add("$ownerLabel ${s.kind} references missing counter '${s.target}'.")
                    }
                    WorldConditionKind.NPC_ATTITUDE_AT_LEAST, WorldConditionKind.NPC_ATTITUDE_AT_MOST, WorldConditionKind.NPC_STATE_IS -> {
                        if (s.target !in castIds) problems.add("$ownerLabel ${s.kind} references missing castSlot '${s.target}'.")
                    }
                    WorldConditionKind.NPC_AT_LOCATION -> {
                        if (s.target !in castIds) problems.add("$ownerLabel NPC_AT_LOCATION references missing castSlot '${s.target}'.")
                        if (s.value !in locIds) problems.add("$ownerLabel NPC_AT_LOCATION references missing locationSlot '${s.value}'.")
                    }
                    WorldConditionKind.LOCATION_ENTERED, WorldConditionKind.AT_LOCATION -> {
                        if (s.target !in locIds) problems.add("$ownerLabel ${s.kind} references missing locationSlot '${s.target}'.")
                    }
                    WorldConditionKind.ITEM_HELD -> {
                        if (s.target !in itemIds) problems.add("$ownerLabel ITEM_HELD references missing itemSlot '${s.target}'.")
                    }
                    else -> {}
                }
            }
        }
    }

    // 5. Module references
    for (mod in skeleton.modules) {
        when (mod) {
            is MechanicModuleSpec.ClockPhase -> {
                if (mod.deadlineOutcome !in skeleton.outcomes) {
                    problems.add("ClockPhase deadlineOutcome '${mod.deadlineOutcome}' is not defined in outcomes.")
                }
                for (ev in mod.scheduledEvents) {
                    checkEffects("ClockPhase event '${ev.id}'", ev.effects)
                }
            }
            is MechanicModuleSpec.ClueVerdict -> {
                if (mod.targetSlotId !in castIds) {
                    problems.add("ClueVerdict targetSlotId '${mod.targetSlotId}' references missing castSlot.")
                }
                if (mod.authoritySlotId.isNotBlank() && mod.authoritySlotId !in castIds) {
                    problems.add("ClueVerdict authoritySlotId '${mod.authoritySlotId}' references missing castSlot.")
                }
                for (clue in mod.clues) {
                    if (clue.locationSlot.isNotBlank() && clue.locationSlot !in locIds) {
                        problems.add("ClueSlotSpec '${clue.clueId}' references missing locationSlot '${clue.locationSlot}'.")
                    }
                    if (clue.viaKnowledgeFactId.isNotBlank() && clue.viaKnowledgeFactId !in factIds) {
                        problems.add("ClueSlotSpec '${clue.clueId}' references missing viaKnowledgeFactId '${clue.viaKnowledgeFactId}'.")
                    }
                }
            }
            is MechanicModuleSpec.Counter -> {
                for (th in mod.thresholds) {
                    if (th.counterKey !in counterKeys) {
                        problems.add("CounterThresholdSpec '${th.thresholdId}' references missing counter '${th.counterKey}'.")
                    }
                    checkEffects("CounterThresholdSpec '${th.thresholdId}'", th.effects)
                }
            }
            is MechanicModuleSpec.SiteClear -> {
                if (mod.siteLocationSlot !in locIds) {
                    problems.add("SiteClear references missing siteLocationSlot '${mod.siteLocationSlot}'.")
                }
                if (mod.successOutcome !in skeleton.outcomes) {
                    problems.add("SiteClear successOutcome '${mod.successOutcome}' is not defined in outcomes.")
                }
                if (mod.defeatOutcome !in skeleton.outcomes) {
                    problems.add("SiteClear defeatOutcome '${mod.defeatOutcome}' is not defined in outcomes.")
                }
                if (mod.fleeOutcome != null && mod.fleeOutcome !in skeleton.outcomes) {
                    problems.add("SiteClear fleeOutcome '${mod.fleeOutcome}' is not defined in outcomes.")
                }
            }
            is MechanicModuleSpec.WaveDefense -> {
                if (mod.defenseLocationSlot !in locIds) {
                    problems.add("WaveDefense references missing defenseLocationSlot '${mod.defenseLocationSlot}'.")
                }
                if (mod.holdOutcome !in skeleton.outcomes) {
                    problems.add("WaveDefense holdOutcome '${mod.holdOutcome}' is not defined in outcomes.")
                }
                if (mod.breachOutcome !in skeleton.outcomes) {
                    problems.add("WaveDefense breachOutcome '${mod.breachOutcome}' is not defined in outcomes.")
                }
            }
        }
    }

    // 6. Custom Rules
    for (rule in skeleton.rules) {
        if (rule.targetSlot.isNotBlank() && rule.targetSlot !in castIds && rule.targetSlot !in locIds && rule.targetSlot !in itemIds) {
            problems.add("Rule '${rule.ruleId}' references missing targetSlot '${rule.targetSlot}'.")
        }
        checkConditionExpr("Rule '${rule.ruleId}'", rule.conditions)
        checkEffects("Rule '${rule.ruleId}'", rule.effects)
        if (rule.narrationFieldId.isNotBlank() && rule.narrationFieldId !in textFieldIds) {
            problems.add("Rule '${rule.ruleId}' references missing narrationFieldId '${rule.narrationFieldId}'.")
        }
    }

    // 7. OutcomeBlocks
    for ((tier, block) in skeleton.outcomes) {
        for (f in block.gainingFactionSlots) {
            if (f !in factionIds) problems.add("OutcomeBlock '$tier' gainingFactionSlots references missing factionSlot '$f'.")
        }
        for (f in block.losingFactionSlots) {
            if (f !in factionIds) problems.add("OutcomeBlock '$tier' losingFactionSlots references missing factionSlot '$f'.")
        }
        checkEffects("OutcomeBlock '$tier'", block.deltas.map { it.effect })
        for (delta in block.deltas) {
            if (delta.summaryFieldId.isNotBlank() && delta.summaryFieldId !in textFieldIds) {
                problems.add("OutcomeBlock '$tier' delta references missing summaryFieldId '${delta.summaryFieldId}'.")
            }
        }
    }

    return problems
}
